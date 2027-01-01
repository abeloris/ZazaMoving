package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.PolylineProjection
import es.zazamoving.core.geo.Projection
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace

/** Qué se está haciendo ahora mismo en el viaje. */
enum class NavPhase {
    /** Andando (al principio, en un transbordo o al final). */
    WALKING,

    /** En la estación Bizi de salida: cogiendo la bici. */
    UNLOCKING,

    /** Pedaleando: lo que importa son los anclajes libres al llegar. */
    CYCLING,

    /** En la parada, esperando el bus o el tranvía. */
    WAITING,

    /** Dentro del bus o del tranvía. */
    RIDING,

    ARRIVED,
}

/** Por dónde va el viaje. */
data class NavProgress(
    val legIndex: Int,
    val phase: NavPhase,
    /** Metros que quedan de este tramo (por su trazado); null sin posición. */
    val metersToLegEnd: Double?,
    /** En bus o tranvía: las paradas que faltan, la última es donde bajar. */
    val upcomingStops: List<LegPlace> = emptyList(),
    /** Más de [NavigationTracker.OFF_ROUTE_METERS] lejos del trazado. */
    val offRoute: Boolean = false,
    /** Si sale de la posición (si no, del reloj). */
    val located: Boolean = false,
    /**
     * Un cambio de tramo visto en una sola lectura (p. ej. "parece que ya
     * estás en el bus"): se espera a una segunda que lo confirme, porque el
     * GPS salta. Es el índice del tramo propuesto.
     */
    val pendingLeg: Int? = null,
    /** Lecturas seguidas fuera de la ruta. */
    val offRouteCount: Int = 0,
) {
    val stopsLeft: Int get() = upcomingStops.size
}

/**
 * Sigue un viaje con la posición del móvil: en qué tramo se está y qué toca.
 * Nunca retrocede de tramo (el GPS salta), y sólo avanza al llegar al final
 * del tramo o al estar claramente sobre uno posterior. Sin posición, se guía
 * por las horas del viaje.
 */
object NavigationTracker {
    const val OFF_ROUTE_METERS = 150.0
    private const val LEG_END_METERS = 45.0
    private const val ON_LEG_METERS = 30.0
    private const val LEFT_LEG_METERS = 70.0
    private const val ARRIVED_METERS = 35.0
    private const val BOARD_RADIUS_METERS = 60.0
    private const val MOVED_AWAY_METERS = 60.0
    private const val TIME_GRACE_MILLIS = 5 * 60_000L

    /** Tantas lecturas seguidas fuera de la ruta y se avisa. */
    const val OFF_ROUTE_WARN_COUNT = 3

    fun shapeOf(leg: Leg): List<Coordinates> = leg.shape.ifEmpty { listOf(leg.from.position, leg.to.position) }

    /**
     * [onboard]: el tramo en el que la persona ha dicho que ya va (bici, bus o
     * tranvía). Manda sobre lo que parezca por el GPS: se pasa a ese tramo si
     * aún no se estaba, y en él no se vuelve a "cogiendo la bici" ni a "esperando".
     */
    fun progress(journey: Journey, position: Coordinates?, nowMillis: Long, previous: NavProgress?, onboard: Onboard? = null): NavProgress {
        val raw = track(journey, position, nowMillis, previous, onboard?.legIndex)
        val leg = onboard?.legIndex?.takeIf { it == raw.legIndex } ?: return raw
        val mode = journey.legs[leg].mode
        return when {
            mode == LegMode.BIZI && raw.phase == NavPhase.UNLOCKING -> raw.copy(phase = NavPhase.CYCLING)
            mode.isTransitMode && raw.phase == NavPhase.WAITING -> {
                val stops = if (raw.located) raw.upcomingStops else stopsOf(journey.legs[leg])
                raw.copy(phase = NavPhase.RIDING, upcomingStops = stops)
            }
            else -> raw
        }
    }

    private val LegMode.isTransitMode: Boolean get() = this == LegMode.BUS || this == LegMode.TRAM

    private fun track(journey: Journey, position: Coordinates?, nowMillis: Long, previous: NavProgress?, onboardLeg: Int?): NavProgress {
        val legs = journey.legs
        if (previous?.phase == NavPhase.ARRIVED) return previous
        // Confirmado que ya se va en un tramo posterior: se salta a él (nunca hacia atrás).
        if (onboardLeg != null && onboardLeg in legs.indices && (previous?.legIndex ?: 0) < onboardLeg) {
            val phase = if (legs[onboardLeg].mode == LegMode.BIZI) NavPhase.CYCLING else NavPhase.RIDING
            val forced = NavProgress(onboardLeg, phase, metersToLegEnd = null, upcomingStops = stopsOf(legs[onboardLeg]))
            return track(journey, position, nowMillis, forced, null)
        }
        if (position == null) {
            // Sin posición, la hora manda, pero con margen: un bus con retraso no
            // debe dar por terminado el tramo sólo porque ha pasado su hora.
            val grace = if (previous != null) TIME_GRACE_MILLIS else 0L
            val byTime = legs.indexOfFirst { nowMillis < it.endMillis + grace }.let { if (it < 0) legs.lastIndex else it }
            val index = maxOf(byTime, previous?.legIndex ?: 0)
            val phase = if (previous?.legIndex == index && previous.phase != NavPhase.ARRIVED) previous.phase else timePhase(legs[index], nowMillis)
            val stops = if (previous?.legIndex == index && previous.upcomingStops.isNotEmpty()) previous.upcomingStops else stopsOf(legs[index])
            return NavProgress(index, phase, metersToLegEnd = previous?.takeIf { it.legIndex == index }?.metersToLegEnd, upcomingStops = stops)
        }
        var index = previous?.legIndex ?: firstLeg(journey, position, nowMillis)
        var projection = project(legs[index], position)
        var pending: Int? = null
        while (index < legs.lastIndex) {
            val next = project(legs[index + 1], position)
            // Llegar al final del tramo es una señal fuerte: se avanza al momento.
            val atEnd = projection.remainingMeters < LEG_END_METERS && position.distanceTo(legs[index].to.position) < LEG_END_METERS * 2
            val onNext = next.offsetMeters < ON_LEG_METERS && projection.offsetMeters > LEFT_LEG_METERS
            // Se ha subido al vehículo sin pasar por el final del tramo a pie (p. ej. otra puerta).
            val boarded = legs[index + 1].mode.isTransit && next.offsetMeters < ON_LEG_METERS &&
                next.alongMeters > MOVED_AWAY_METERS && projection.remainingMeters < LEFT_LEG_METERS * 2
            if (!atEnd && !onNext && !boarded) break
            // Las otras dos, sólo si la lectura anterior ya lo proponía.
            if (!atEnd && previous?.pendingLeg != index + 1) {
                pending = index + 1
                break
            }
            index++
            projection = next
        }
        val leg = legs[index]
        val finalDestination = legs.last().to.position
        val last = index == legs.lastIndex
        val arrived = (last && projection.remainingMeters < ARRIVED_METERS) ||
            // Llegar al destino por otro camino también cuenta (pero no nada más empezar).
            (position.distanceTo(finalDestination) < ARRIVED_METERS && (index > 0 || legs.size == 1))
        if (arrived) return NavProgress(index, NavPhase.ARRIVED, 0.0, located = true)
        val phase = when (leg.mode) {
            LegMode.WALK, LegMode.OTHER -> NavPhase.WALKING
            LegMode.BIZI ->
                if (projection.alongMeters < MOVED_AWAY_METERS && position.distanceTo(leg.from.position) < BOARD_RADIUS_METERS) {
                    NavPhase.UNLOCKING
                } else {
                    NavPhase.CYCLING
                }
            LegMode.BUS, LegMode.TRAM ->
                if (previous?.legIndex == index && previous.phase == NavPhase.RIDING) {
                    NavPhase.RIDING // una vez dentro, no se vuelve a "esperando" por un salto del GPS
                } else if (projection.alongMeters < MOVED_AWAY_METERS || position.distanceTo(leg.from.position) < BOARD_RADIUS_METERS) {
                    NavPhase.WAITING
                } else {
                    NavPhase.RIDING
                }
        }
        val upcoming = if (phase == NavPhase.RIDING) stopsAhead(leg, projection.alongMeters) else stopsOf(leg)
        val offRoute = projection.offsetMeters > OFF_ROUTE_METERS
        return NavProgress(
            legIndex = index,
            phase = phase,
            metersToLegEnd = projection.remainingMeters,
            upcomingStops = if (leg.mode.isTransit) upcoming else emptyList(),
            offRoute = offRoute,
            located = true,
            pendingLeg = pending,
            offRouteCount = if (offRoute) (previous?.offRouteCount ?: 0) + 1 else 0,
        )
    }

    private val LegMode.isTransit: Boolean get() = this == LegMode.BUS || this == LegMode.TRAM

    private fun project(leg: Leg, position: Coordinates): Projection =
        PolylineProjection.project(shapeOf(leg), position)!!

    /**
     * Al empezar: el tramo sobre el que se está, prefiriendo el que toca por
     * la hora si hay varios cerca (ida y vuelta por la misma calle).
     */
    private fun firstLeg(journey: Journey, position: Coordinates, nowMillis: Long): Int {
        val byTime = journey.legs.indexOfFirst { nowMillis < it.endMillis }.coerceAtLeast(0)
        val close = journey.legs.indices.filter { project(journey.legs[it], position).offsetMeters < LEFT_LEG_METERS }
        return when {
            close.isEmpty() -> 0
            byTime in close -> byTime
            else -> close.first()
        }
    }

    private fun timePhase(leg: Leg, nowMillis: Long): NavPhase = when (leg.mode) {
        LegMode.WALK, LegMode.OTHER -> NavPhase.WALKING
        LegMode.BIZI -> if (nowMillis < leg.startMillis + 60_000) NavPhase.UNLOCKING else NavPhase.CYCLING
        LegMode.BUS, LegMode.TRAM -> if (nowMillis < leg.startMillis) NavPhase.WAITING else NavPhase.RIDING
    }

    /** Todas las paradas del tramo (intermedias y la de bajada). */
    fun stopsOf(leg: Leg): List<LegPlace> = if (leg.mode.isTransit) leg.stops + leg.to else emptyList()

    /** Las paradas que aún no se han pasado. */
    private fun stopsAhead(leg: Leg, riderAlong: Double): List<LegPlace> {
        val shape = shapeOf(leg)
        val all = stopsOf(leg)
        val ahead = all.filter { stop ->
            val along = PolylineProjection.project(shape, stop.position)?.alongMeters ?: Double.MAX_VALUE
            along > riderAlong + PASSED_MARGIN_METERS
        }
        // La de bajada siempre queda hasta llegar.
        return ahead.ifEmpty { listOf(leg.to) }
    }

    private const val PASSED_MARGIN_METERS = 15.0

    /** Largo del trazado de un tramo, en metros. */
    fun lengthOf(leg: Leg): Double = shapeOf(leg).zipWithNext { a, b -> a.distanceTo(b) }.sum()

    /**
     * Cuándo se llega al final de un tramo en vehículo. Ya subido, sale de la
     * marcha real y no del horario: si se cogió el bus anterior o el siguiente,
     * la hora de bajada sigue siendo buena. Con posición, por lo que queda del
     * trazado; sin ella, la duración prevista desde que se subió.
     */
    fun legEndEta(leg: Leg, progress: NavProgress, onboard: Onboard?, nowMillis: Long): Long {
        val boarded = onboard?.takeIf { it.legIndex == progress.legIndex } ?: return maxOf(leg.endMillis, nowMillis)
        val remaining = progress.metersToLegEnd
        val length = lengthOf(leg)
        val eta = if (progress.located && remaining != null && length > 0) {
            nowMillis + (leg.durationMillis * (remaining / length).coerceIn(0.0, 1.0)).toLong()
        } else {
            boarded.sinceMillis + leg.durationMillis
        }
        return maxOf(eta, nowMillis)
    }

    /**
     * Hora de llegada al destino. Con el último vehículo ya cogido, la del
     * tramo más lo que queda a pie; si aún falta otro bus o tranvía, la
     * prevista (su hora manda).
     */
    fun arrivalEta(journey: Journey, progress: NavProgress, onboard: Onboard?, nowMillis: Long): Long {
        val legs = journey.legs
        val leg = legs.getOrNull(progress.legIndex) ?: return journey.endMillis
        if (onboard?.legIndex != progress.legIndex) return journey.endMillis
        val after = legs.drop(progress.legIndex + 1)
        if (after.any { it.mode.isTransitMode }) return journey.endMillis
        return legEndEta(leg, progress, onboard, nowMillis) + after.sumOf { it.durationMillis }
    }
}
