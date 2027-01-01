package es.zazamoving.core.streets

import es.zazamoving.core.geo.Coordinates

/**
 * Rutas a pie en el propio móvil, por aceras, calles peatonales y pasos:
 * el camino más corto, con las escaleras y los caminos de tierra algo más
 * "largos". Sin sentidos únicos.
 */
class WalkRouter(private val graph: StreetGraph) {

    /** De [from] a [to] a [metersPerSecond], o null si alguno está lejos de una calle o no hay camino. */
    fun route(from: Coordinates, to: Coordinates, metersPerSecond: Double): StreetRoute? {
        val start = graph.nearestNode(from, graph.edgeWalk) ?: return null
        val goal = graph.nearestNode(to, graph.edgeWalk) ?: return null
        if (start == goal) return StreetRoute(listOf(from, to), from.distanceTo(to), from.distanceTo(to) / metersPerSecond)
        val path = graph.search(start, goal, graph.edgeWalk, 1.0) ?: return null
        val meters = path.sumOf { graph.edgeMeters[it].toDouble() }
        return StreetRoute.of(graph, from, to, path, meters / metersPerSecond, metersPerSecond)
    }
}
