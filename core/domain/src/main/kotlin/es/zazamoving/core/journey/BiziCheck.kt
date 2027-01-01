package es.zazamoving.core.journey

import es.zazamoving.core.navigation.BiziPickup
import es.zazamoving.core.navigation.BiziRedirect
import es.zazamoving.core.transport.BiziStation

/**
 * Las estaciones Bizi de un viaje de Transitous, comprobadas con las bicis y los
 * anclajes de ahora. Transitous lee el GBFS con minutos de retraso y a veces hacía
 * salir de una estación vacía (dic. 2026: "21-Aranda: C. Augusto" con 0 bicis).
 * Se eligen las alternativas con los criterios de la navegación ([BiziPickup],
 * [BiziRedirect]).
 */
object BiziCheck {
    /** Más allá de esto la disponibilidad de ahora no dice nada de la de entonces. */
    const val LIVE_WINDOW_MILLIS = 30 * 60_000L

    /** Lo que se alarga andar o pedalear por las calles respecto a la línea recta. */
    private const val DETOUR = 1.3

    private const val DEFAULT_BIKE_SPEED = 4.0

    /** Margen para coger el bus o tranvía siguiente si ahora se tarda más. */
    private const val CONNECTION_MARGIN_MILLIS = 60_000L

    /** [journey] con estaciones que sirven; [changedBikeLegs], los tramos en bici que hay que volver a trazar. */
    data class Checked(val journey: Journey, val changedBikeLegs: Set<Int>)

    /**
     * El viaje con estaciones que tengan bicis al salir y sitio al llegar, o null si
     * alguna está vacía (o llena, o cerrada) y no hay otra cerca que sirva. Con una
     * sola bici o un solo anclaje y nada mejor cerca, se deja como está.
     */
    fun check(journey: Journey, stations: Collection<BiziStation>, walkSpeed: Double, nowMillis: Long): Checked? {
        if (stations.isEmpty() || !journey.usesBizi) return Checked(journey, emptySet())
        val byNumber = stations.filter { it.number != null }.associateBy { it.number }
        var legs = journey.legs
        val changed = mutableSetOf<Int>()
        var index = 0
        while (index < legs.size) {
            val leg = legs[index]
            if (leg.mode != LegMode.BIZI || leg.startMillis - nowMillis > LIVE_WINDOW_MILLIS) {
                index++
                continue
            }
            val pickup = leg.from.biziNumber?.let(byNumber::get)
            if (pickup != null && BiziPickup.needsAlternative(pickup)) {
                val walker = legs.getOrNull(index - 1)?.takeIf { it.mode == LegMode.WALK }?.from?.position ?: leg.from.position
                val other = BiziPickup.alternative(stations, walker, pickup.position, leg.to.position, exclude = emptySet())
                if (other != null) {
                    val before = legs.size
                    legs = movePickup(legs, index, other, walkSpeed) ?: return null
                    index += legs.size - before
                    changed += index
                } else if (!pickup.inService || pickup.bikesAvailable <= 0) {
                    return null
                }
            }
            val bike = legs[index]
            val dropOff = bike.to.biziNumber?.let(byNumber::get)
            if (dropOff != null && BiziRedirect.needsAlternative(dropOff)) {
                val destination = BiziRedirect.finalDestination(Journey(legs), index)
                val exclude = setOfNotNull(bike.from.biziNumber?.let(byNumber::get)?.key?.apiId)
                val other = BiziRedirect.alternative(stations, bike.from.position, destination, exclude)
                if (other != null) {
                    legs = moveDropOff(legs, index, other, walkSpeed) ?: return null
                    changed += index
                } else if (!dropOff.inService || dropOff.docksAvailable <= 0) {
                    return null
                }
            }
            index++
        }
        return Checked(if (legs === journey.legs) journey else Journey(legs), changed)
    }

    /** Coger la bici en [station]: se anda hasta ella (desde donde se empezaba a andar) y se pedalea desde allí. */
    private fun movePickup(legs: List<Leg>, bikeIndex: Int, station: BiziStation, walkSpeed: Double): List<Leg>? {
        val result = legs.toMutableList()
        val bike = result[bikeIndex]
        val place = LegPlace(station.name, station.position, station.number)
        val walkIndex = bikeIndex - 1
        val start: Long
        var index = bikeIndex
        if (result.getOrNull(walkIndex)?.mode == LegMode.WALK) {
            val walk = result[walkIndex]
            start = walk.startMillis
            result[walkIndex] = walking(walk.from, place, start, walkSpeed)
        } else {
            // Se salía justo de la estación: ahora hay que andar hasta la otra.
            start = bike.startMillis
            result.add(bikeIndex, walking(bike.from.copy(biziNumber = null), place, start, walkSpeed))
            index++
        }
        result[index] = cycling(bike, place, bike.to, result[index - 1].endMillis)
        return retime(result, index, bike.endMillis)
    }

    /** Dejar la bici en [station] y andar desde allí hasta donde se iba. */
    private fun moveDropOff(legs: List<Leg>, bikeIndex: Int, station: BiziStation, walkSpeed: Double): List<Leg>? {
        val result = legs.toMutableList()
        val bike = result[bikeIndex]
        val place = LegPlace(station.name, station.position, station.number)
        result[bikeIndex] = cycling(bike, bike.from, place, bike.startMillis)
        val next = result.getOrNull(bikeIndex + 1)
        val oldEnd = next?.takeIf { it.mode == LegMode.WALK }?.endMillis ?: bike.endMillis
        if (next?.mode == LegMode.WALK) {
            result[bikeIndex + 1] = walking(place, next.to, result[bikeIndex].endMillis, walkSpeed)
        } else {
            // La bici acababa en la estación (fin del viaje o la parada al lado): ahora se anda hasta allí.
            result.add(bikeIndex + 1, walking(place, bike.to.copy(biziNumber = null), result[bikeIndex].endMillis, walkSpeed))
        }
        return retime(result, bikeIndex + 1, oldEnd)
    }

    /**
     * Lo que va después de [lastChanged] se corre lo que se tarde de más o de menos
     * (el tramo terminaba antes en [oldEnd]), hasta el próximo bus o tranvía, que no
     * cambia de hora: null si ya no se llega a cogerlo.
     */
    private fun retime(legs: MutableList<Leg>, lastChanged: Int, oldEnd: Long): List<Leg>? {
        var index = lastChanged + 1
        var previousEnd = legs[lastChanged].endMillis
        while (index < legs.size && !legs[index].isTransit) {
            val leg = legs[index]
            legs[index] = leg.copy(startMillis = previousEnd, endMillis = previousEnd + leg.durationMillis)
            previousEnd = legs[index].endMillis
            index++
        }
        val transit = legs.getOrNull(index) ?: return legs
        return legs.takeIf { previousEnd <= transit.startMillis - CONNECTION_MARGIN_MILLIS || previousEnd <= oldEnd }
    }

    private val Leg.isTransit: Boolean get() = mode == LegMode.BUS || mode == LegMode.TRAM || mode == LegMode.OTHER

    private fun walking(from: LegPlace, to: LegPlace, start: Long, walkSpeed: Double): Leg {
        val meters = from.position.distanceTo(to.position) * DETOUR
        return Leg(
            mode = LegMode.WALK,
            from = from,
            to = to,
            startMillis = start,
            endMillis = start + (meters / walkSpeed * 1000).toLong(),
            distanceMeters = meters,
            line = null,
            headsign = null,
            intermediateStops = 0,
            realTime = false,
            shape = listOf(from.position, to.position),
        )
    }

    /** El tramo en bici entre otras estaciones, a la velocidad que llevaba; en línea recta hasta que se trace por las calles. */
    private fun cycling(bike: Leg, from: LegPlace, to: LegPlace, start: Long): Leg {
        val oldMeters = bike.distanceMeters ?: (bike.from.position.distanceTo(bike.to.position) * DETOUR)
        val speed = if (oldMeters > 0 && bike.durationMillis > 0) oldMeters / (bike.durationMillis / 1000.0) else DEFAULT_BIKE_SPEED
        val meters = from.position.distanceTo(to.position) * DETOUR
        return bike.copy(
            from = from,
            to = to,
            startMillis = start,
            endMillis = start + (meters / speed * 1000).toLong(),
            distanceMeters = meters,
            shape = listOf(from.position, to.position),
        )
    }
}
