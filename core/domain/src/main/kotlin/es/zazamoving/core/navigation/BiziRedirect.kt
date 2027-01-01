package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.PolylineProjection
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.BiziStation

/**
 * Yendo en Bizi: si la estación de destino se queda sin anclajes (o fuera de
 * servicio) cuando ya se está llegando, busca otra cerca del destino final y
 * cambia el viaje para dejar la bici allí.
 */
object BiziRedirect {
    /** Con tan pocos anclajes libres, se busca otra (puede llenarse antes de llegar). */
    const val LOW_DOCKS = 1

    /** Una alternativa tiene que tener al menos estos, para no saltar de una casi llena a otra. */
    const val MIN_DOCKS = 3

    /** Se mira cuando quedan menos de estos metros de bici. */
    const val APPROACH_METERS = 700.0

    /** Lo más lejos del destino final que se acepta dejar la bici. */
    const val MAX_WALK_METERS = 800.0

    fun needsAlternative(station: BiziStation?): Boolean =
        station != null && (!station.inService || station.docksAvailable <= LOW_DOCKS)

    /**
     * La mejor estación para dejar la bici: con sitio, en servicio, y la que
     * menos haga andar hasta [destination] (el pedaleo extra cuenta la mitad).
     */
    fun alternative(
        stations: Collection<BiziStation>,
        rider: Coordinates,
        destination: Coordinates,
        exclude: Set<String>,
    ): BiziStation? = stations.asSequence()
        .filter { it.inService && it.docksAvailable >= MIN_DOCKS && it.key.apiId !in exclude }
        .map { it to it.position.distanceTo(destination) }
        .filter { (_, walk) -> walk <= MAX_WALK_METERS }
        .minByOrNull { (station, walk) -> walk + 0.5 * station.position.distanceTo(rider) }
        ?.first

    /** Dónde se quiere llegar al final: el final del viaje (o, si la bici es lo último, la propia estación). */
    fun finalDestination(journey: Journey, bikeLeg: Int): Coordinates =
        journey.legs.drop(bikeLeg + 1).lastOrNull()?.to?.position ?: journey.legs[bikeLeg].to.position

    /**
     * El viaje con la bici dejándose en [station]: el tramo en bici se corta
     * donde va el ciclista y sigue recto a la nueva estación; el tramo a pie
     * siguiente sale de ella.
     */
    fun redirect(journey: Journey, bikeLeg: Int, station: BiziStation, rider: Coordinates): Journey {
        val legs = journey.legs.toMutableList()
        val leg = legs[bikeLeg]
        require(leg.mode == LegMode.BIZI)
        val place = LegPlace(station.name, station.position, station.number)
        val shape = NavigationTracker.shapeOf(leg)
        val along = PolylineProjection.project(shape, rider)?.alongMeters ?: 0.0
        legs[bikeLeg] = leg.copy(to = place, shape = PolylineProjection.cut(shape, along) + station.position)
        val next = legs.getOrNull(bikeLeg + 1)
        if (next != null && next.mode == LegMode.WALK) {
            val walk = station.position.distanceTo(next.to.position)
            legs[bikeLeg + 1] = next.copy(from = place, shape = listOf(station.position, next.to.position), distanceMeters = walk)
        } else if (next == null && station.position.distanceTo(leg.to.position) > 30) {
            // La bici era lo último: hay que andar de la nueva estación a la que se quería.
            legs += Leg(
                mode = LegMode.WALK,
                from = place,
                to = LegPlace(leg.to.name, leg.to.position),
                startMillis = leg.endMillis,
                endMillis = leg.endMillis + (station.position.distanceTo(leg.to.position) / 1.3 * 1000).toLong(),
                distanceMeters = station.position.distanceTo(leg.to.position),
                line = null,
                headsign = null,
                intermediateStops = 0,
                realTime = false,
                shape = listOf(station.position, leg.to.position),
            )
        }
        return Journey(legs)
    }
}
