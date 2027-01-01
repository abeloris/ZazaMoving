package es.zazamoving.core.journey

import es.zazamoving.core.streets.StreetRoute

/**
 * Tramos en Bizi por carril bici: Transitous busca el camino más rápido, así que la
 * bici se recalcula en el móvil (core/bike) y Transitous sigue eligiendo estaciones
 * y horarios. Medido (dic. 2026): Pilar → Delicias 88 % por carril bici (Transitous 37 %).
 */
object BikeLanes {
    /** Si el tramo por carril bici es mucho más largo que el original, no compensa. */
    const val MAX_EXTRA_RATIO = 1.5

    /** Tramos más cortos que esto no se recalculan (no hay nada que elegir). */
    const val MIN_LEG_METERS = 300.0

    /** Margen para coger el bus o tranvía siguiente si la bici tarda más. */
    private const val CONNECTION_MARGIN_MILLIS = 60_000L

    /** Los tramos en Bizi que vale la pena recalcular. */
    fun legsToImprove(journey: Journey): List<Int> = journey.legs.indices.filter { index ->
        val leg = journey.legs[index]
        leg.mode == LegMode.BIZI && (leg.distanceMeters ?: leg.from.position.distanceTo(leg.to.position)) >= MIN_LEG_METERS
    }

    /**
     * El viaje con el tramo [legIndex] por [route], o null si no conviene:
     * demasiado más largo, o haría perder el bus o tranvía siguiente. Lo que
     * va después (andar) se corre lo que tarde de más o de menos la bici,
     * hasta el próximo bus o tranvía, cuya hora no cambia.
     */
    fun apply(journey: Journey, legIndex: Int, route: StreetRoute): Journey? {
        val legs = journey.legs.toMutableList()
        val leg = legs.getOrNull(legIndex)?.takeIf { it.mode == LegMode.BIZI } ?: return null
        val original = leg.distanceMeters ?: leg.from.position.distanceTo(leg.to.position)
        if (original > 0 && route.meters > original * MAX_EXTRA_RATIO) return null
        // El trazado empieza y acaba en las estaciones, aunque la ruta salga de la calle más cercana.
        val shape = listOf(leg.from.position) + route.shape + leg.to.position
        val end = leg.startMillis + (route.seconds * 1000).toLong()
        val delta = end - leg.endMillis
        legs[legIndex] = leg.copy(endMillis = end, distanceMeters = route.meters, shape = shape)
        var index = legIndex + 1
        while (index < legs.size && legs[index].mode != LegMode.BUS && legs[index].mode != LegMode.TRAM) {
            val next = legs[index]
            legs[index] = next.copy(startMillis = next.startMillis + delta, endMillis = next.endMillis + delta)
            index++
        }
        // Un bus o tranvía después: hay que llegar a tiempo a la parada.
        val transit = legs.getOrNull(index)
        if (transit != null && legs[index - 1].endMillis > transit.startMillis - CONNECTION_MARGIN_MILLIS && delta > 0) return null
        return Journey(legs)
    }
}
