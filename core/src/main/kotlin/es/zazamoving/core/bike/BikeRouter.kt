package es.zazamoving.core.bike

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.streets.StreetGraph
import es.zazamoving.core.streets.StreetRoute
import kotlin.math.atan2
import kotlin.math.cos

/**
 * Rutas en bici en el propio móvil, como las calcula CoMaps / Organic Maps:
 * A* sobre los tramos (no sobre los nodos), para poder sumar lo que cuesta
 * cada giro según de qué vía a qué vía se gira. El coste de un tramo es su
 * largo entre la velocidad "de preferencia" del [BikeModel]; la hora, con la
 * velocidad real.
 */
class BikeRouter(private val graph: StreetGraph) {

    /** De [from] a [to], o null si alguno no está cerca de una vía o no hay camino. */
    fun route(from: Coordinates, to: Coordinates): StreetRoute? {
        val start = graph.nearestNode(from, graph.edgeWeight) ?: return null
        val goal = graph.nearestNode(to, graph.edgeWeight) ?: return null
        if (start == goal) return StreetRoute(listOf(from, to), from.distanceTo(to), 0.0)
        val path = graph.search(start, goal, graph.edgeWeight, 3.6 / BikeModel.MAX_WEIGHT_KMH, ::turn) ?: return null
        var seconds = 0.0
        for (i in path.indices) {
            seconds += graph.edgeEta[path[i]]
            if (i > 0) seconds += turn(path[i - 1], path[i])
        }
        return StreetRoute.of(graph, from, to, path, seconds, WALK_BIKE_MPS)
    }

    /** Lo que cuesta pasar del tramo [from] al [to]: nada si se sigue por la misma vía. */
    private fun turn(from: Int, to: Int): Double {
        val fromWay = graph.edgeWay[from]
        val toWay = graph.edgeWay[to]
        if (fromWay == toWay) return 0.0
        val angle = angle(graph.edgeFrom[from], graph.edgeTo[from], graph.edgeTo[to])
        return BikeModel.turnPenalty(graph.wayHighway[fromWay], graph.wayHighway[toWay], angle)
    }

    /** Ángulo de giro en [b] yendo de [a] a [c], en grados: positivo a la izquierda. */
    private fun angle(a: Int, b: Int, c: Int): Double {
        val k = cos(Math.toRadians(graph.latDeg(b)))
        val x1 = (graph.lonDeg(b) - graph.lonDeg(a)) * k
        val y1 = graph.latDeg(b) - graph.latDeg(a)
        val x2 = (graph.lonDeg(c) - graph.lonDeg(b)) * k
        val y2 = graph.latDeg(c) - graph.latDeg(b)
        return Math.toDegrees(atan2(x1 * y2 - y1 * x2, x1 * x2 + y1 * y2))
    }

    private companion object {
        /** Lo que se anda hasta la vía y desde ella, con la bici en la mano. */
        const val WALK_BIKE_MPS = 1.1
    }
}
