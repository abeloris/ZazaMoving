package es.zazamoving.core.journey

import es.zazamoving.core.streets.StreetRoute

/**
 * Da trazado por las calles a los tramos a pie que vienen en línea recta, sin cambiar
 * sus horas.
 */
object WalkShapes {
    /** Más corto que esto, la línea recta ya vale. */
    const val MIN_METERS = 40.0

    /** Si la ruta por la calle es muchísimo más larga, algo va mal (punto en el sitio equivocado): mejor recta. */
    private const val MAX_RATIO = 3.0

    /** Los tramos a pie sin trazado propio. */
    fun legsToShape(journey: Journey): List<Int> = journey.legs.indices.filter { index ->
        val leg = journey.legs[index]
        leg.mode == LegMode.WALK && leg.shape.size <= 2 && leg.from.position.distanceTo(leg.to.position) >= MIN_METERS
    }

    /** El viaje con el tramo [legIndex] por [route], o null si no encaja. */
    fun apply(journey: Journey, legIndex: Int, route: StreetRoute): Journey? {
        val leg = journey.legs.getOrNull(legIndex)?.takeIf { it.mode == LegMode.WALK } ?: return null
        if (route.meters > leg.from.position.distanceTo(leg.to.position) * MAX_RATIO + 100) return null
        val shape = listOf(leg.from.position) + route.shape + leg.to.position
        return Journey(journey.legs.toMutableList().also { it[legIndex] = leg.copy(shape = shape, distanceMeters = route.meters) })
    }
}
