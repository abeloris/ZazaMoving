package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates

/** Cómo se recorre un tramo. */
enum class LegMode { WALK, BIZI, BUS, TRAM, OTHER }

/** Un extremo de un tramo: parada, estación Bizi o punto suelto. */
data class LegPlace(
    val name: String,
    val position: Coordinates,
    /** Número de la estación Bizi ("105"), sacado del nombre "105-Dr. Horno". */
    val biziNumber: String? = null,
)

/** Un tramo de un viaje. Las horas son milisegundos desde 1970 (UTC). */
data class Leg(
    val mode: LegMode,
    val from: LegPlace,
    val to: LegPlace,
    val startMillis: Long,
    val endMillis: Long,
    val distanceMeters: Double?,
    /** Línea ("L1", "35", "T13-01"); vacío al andar o en Bizi. */
    val line: String?,
    /** Hacia dónde va el vehículo ("Avenida de la Academia"). */
    val headsign: String?,
    /** Paradas intermedias, sin contar origen ni destino. */
    val intermediateStops: Int,
    /** Si la hora viene del tiempo real del operador (si no, del horario). */
    val realTime: Boolean,
    val shape: List<Coordinates>,
    /**
     * La hora es aproximada: sale de la frecuencia de la línea, no de un
     * horario ni del tiempo real (rutas de bus calculadas en el móvil).
     */
    val estimated: Boolean = false,
    /**
     * Paradas intermedias con su nombre y posición, en orden (vacío si la
     * fuente no las da). Sirven para seguir el viaje parada a parada.
     */
    val stops: List<LegPlace> = emptyList(),
) {
    val durationMillis: Long get() = endMillis - startMillis
}

/** Un viaje puerta a puerta. */
data class Journey(val legs: List<Leg>) {
    val startMillis: Long get() = legs.first().startMillis
    val endMillis: Long get() = legs.last().endMillis
    val durationMillis: Long get() = endMillis - startMillis

    val usesBizi: Boolean get() = legs.any { it.mode == LegMode.BIZI }

    fun uses(mode: LegMode): Boolean = legs.any { it.mode == mode }

    val walkingMillis: Long get() = legs.filter { it.mode == LegMode.WALK }.sumOf { it.durationMillis }

    /** Para quitar duplicados: mismos modos, líneas y paradas, a la misma hora. */
    internal val signature: String
        get() = legs.joinToString("|") { "${it.mode}:${it.line}:${it.from.name}:${it.to.name}" } + "@" + startMillis / 60_000
}

/** Qué opciones se muestran: todas, o las que usan ese modo (un viaje bus + tranvía sale en los dos). */
enum class JourneyFilter { ALL, BUS, TRAM, BIZI }

object JourneyRanking {
    /**
     * Une los resultados de varias consultas: quita duplicados y ordena por
     * hora de llegada y, a igualdad, por menos minutos andando.
     */
    fun merge(vararg groups: List<Journey>): List<Journey> =
        groups.asSequence().flatten()
            .distinctBy { it.signature }
            .sortedWith(compareBy<Journey> { it.endMillis }.thenBy { it.walkingMillis })
            .toList()

    fun filter(journeys: List<Journey>, filter: JourneyFilter): List<Journey> = when (filter) {
        JourneyFilter.ALL -> journeys
        JourneyFilter.BUS -> journeys.filter { it.uses(LegMode.BUS) }
        JourneyFilter.TRAM -> journeys.filter { it.uses(LegMode.TRAM) }
        JourneyFilter.BIZI -> journeys.filter { it.usesBizi }
    }
}
