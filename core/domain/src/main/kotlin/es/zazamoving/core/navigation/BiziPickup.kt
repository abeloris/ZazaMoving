package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.PolylineProjection
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.BiziStation

/**
 * Andando a coger la Bizi: si la estación de salida se queda sin bicis (o
 * fuera de servicio) antes de llegar, busca otra cerca con bicis y cambia el
 * viaje para cogerla allí. Lo mismo que [BiziRedirect] hace con la de llegada.
 */
object BiziPickup {
    /** Con tan pocas bicis se busca otra (la última puede estar estropeada o la coge otro). */
    const val LOW_BIKES = 1

    /** Una alternativa tiene que tener al menos estas. */
    const val MIN_BIKES = 3

    /** Se mira cuando quedan menos de estos metros andando hasta la estación. */
    const val APPROACH_METERS = 600.0

    /** Lo más lejos de la estación prevista que se acepta ir a otra. */
    const val MAX_DETOUR_METERS = 600.0

    fun needsAlternative(station: BiziStation?): Boolean =
        station != null && (!station.inService || station.bikesAvailable <= LOW_BIKES)

    /**
     * La mejor estación para coger la bici: con bicis, en servicio, cerca de la
     * prevista, y la que menos haga andar desde [walker] (lo que se aleje del
     * sitio donde se deja la bici, [dropOff], cuenta la mitad).
     */
    fun alternative(
        stations: Collection<BiziStation>,
        walker: Coordinates,
        planned: Coordinates,
        dropOff: Coordinates,
        exclude: Set<String>,
    ): BiziStation? = stations.asSequence()
        .filter { it.inService && it.bikesAvailable >= MIN_BIKES && it.key.apiId !in exclude }
        .filter { it.position.distanceTo(planned) <= MAX_DETOUR_METERS }
        .minByOrNull { it.position.distanceTo(walker) + 0.5 * (it.position.distanceTo(dropOff) - planned.distanceTo(dropOff)).coerceAtLeast(0.0) }

    /**
     * El viaje cogiendo la bici en [station]: el tramo a pie [walkLeg] sigue
     * hasta donde va la persona y de ahí recto a la nueva estación; el tramo
     * en bici sale de ella y se une a su trazado por el punto más cercano.
     */
    fun redirect(journey: Journey, walkLeg: Int, station: BiziStation, walker: Coordinates): Journey {
        val legs = journey.legs.toMutableList()
        val walk = legs[walkLeg]
        val bike = legs[walkLeg + 1]
        require(walk.mode == LegMode.WALK && bike.mode == LegMode.BIZI)
        val place = LegPlace(station.name, station.position, station.number)

        val walkShape = NavigationTracker.shapeOf(walk)
        val walked = PolylineProjection.project(walkShape, walker)?.alongMeters ?: 0.0
        val newWalk = PolylineProjection.cut(walkShape, walked) + station.position
        legs[walkLeg] = walk.copy(to = place, shape = newWalk, distanceMeters = PolylineProjection.length(newWalk))

        val bikeShape = NavigationTracker.shapeOf(bike)
        val joinAt = PolylineProjection.project(bikeShape, station.position)?.alongMeters ?: 0.0
        val newBike = listOf(station.position) + rest(bikeShape, joinAt)
        legs[walkLeg + 1] = bike.copy(from = place, shape = newBike, distanceMeters = PolylineProjection.length(newBike))
        return Journey(legs)
    }

    /** El trazado desde [alongMeters] hasta el final. */
    private fun rest(shape: List<Coordinates>, alongMeters: Double): List<Coordinates> {
        if (shape.size < 2) return shape
        val total = PolylineProjection.length(shape)
        return PolylineProjection.cut(shape.reversed(), (total - alongMeters).coerceAtLeast(0.0)).reversed()
    }
}
