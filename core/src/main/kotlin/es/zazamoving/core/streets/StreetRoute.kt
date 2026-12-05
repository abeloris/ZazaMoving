package es.zazamoving.core.streets

import es.zazamoving.core.geo.Coordinates

/** Una ruta por las calles: el trazado (de [shape] primero a último), metros y segundos. */
class StreetRoute(
    val shape: List<Coordinates>,
    val meters: Double,
    val seconds: Double,
    /** Los tramos del grafo por los que va (para pruebas y diagnóstico). */
    internal val edges: IntArray = IntArray(0),
) {
    internal companion object {
        /**
         * La ruta de [from] a [to] por los tramos [path], con [seconds] por las
         * calles más lo que se tarda, a [accessMps], desde los puntos hasta la calle.
         */
        fun of(graph: StreetGraph, from: Coordinates, to: Coordinates, path: IntArray, seconds: Double, accessMps: Double): StreetRoute {
            val shape = ArrayList<Coordinates>(path.size + 3)
            shape += from
            shape += graph.position(graph.edgeFrom[path.first()])
            path.forEach { shape += graph.position(graph.edgeTo[it]) }
            shape += to
            val access = from.distanceTo(shape[1]) + shape[shape.size - 2].distanceTo(to)
            val meters = access + path.sumOf { graph.edgeMeters[it].toDouble() }
            return StreetRoute(shape, meters, seconds + access / accessMps, path)
        }
    }
}
