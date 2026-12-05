package es.zazamoving.core.streets

import es.zazamoving.core.bike.BikeModel
import es.zazamoving.core.geo.Coordinates
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor

/**
 * Las calles de Zaragoza (assets/streets/graph.bin, de tools/street_graph.py)
 * como grafo dirigido: un tramo por cada par de nodos seguidos de una vía y
 * sentido. Cada tramo lleva su coste en bici (del [BikeModel]; infinito si en
 * bici no se puede ir por ahí o en ese sentido) y a pie (infinito si no se
 * puede andar por él).
 */
class StreetGraph private constructor(
    private val lat: IntArray,
    private val lon: IntArray,
    /** Tramos que salen de cada nodo: de firstEdge[n] a firstEdge[n + 1]. */
    internal val firstEdge: IntArray,
    internal val edgeTo: IntArray,
    internal val edgeFrom: IntArray,
    internal val edgeMeters: FloatArray,
    /** En bici: segundos "de preferencia" y reales. */
    internal val edgeWeight: FloatArray,
    internal val edgeEta: FloatArray,
    /** A pie: metros "de preferencia" (las escaleras y la tierra cuentan algo más). */
    internal val edgeWalk: FloatArray,
    /** Vía a la que pertenece el tramo (para no penalizar seguir recto por la misma). */
    internal val edgeWay: IntArray,
    internal val wayHighway: Array<String>,
) {
    val nodeCount: Int get() = lat.size
    val edgeCount: Int get() = edgeTo.size

    fun position(node: Int) = Coordinates(lat[node] / 1e6, lon[node] / 1e6)

    internal fun latDeg(node: Int) = lat[node] / 1e6
    internal fun lonDeg(node: Int) = lon[node] / 1e6

    /** Si de [node] sale algún tramo por el que se pueda ir así. */
    internal fun hasExit(node: Int, cost: FloatArray): Boolean =
        (firstEdge[node] until firstEdge[node + 1]).any { cost[it] != Float.POSITIVE_INFINITY }

    // --- Nodo más cercano a un punto, con una rejilla ---

    private val cellIndex = HashMap<Long, IntArray>()

    private fun cellKey(y: Long, x: Long) = (y shl 32) xor (x and 0xFFFFFFFFL)

    private fun buildIndex() {
        val lists = HashMap<Long, MutableList<Int>>()
        for (node in 0 until nodeCount) {
            if (firstEdge[node + 1] == firstEdge[node]) continue
            val key = cellKey(floor(latDeg(node) / CELL_DEGREES).toLong(), floor(lonDeg(node) / CELL_DEGREES).toLong())
            lists.getOrPut(key) { mutableListOf() } += node
        }
        lists.forEach { (key, nodes) -> cellIndex[key] = nodes.toIntArray() }
    }

    /** El nodo más cercano a [point] (a menos de [maxMeters]) desde el que se puede salir con [cost]. */
    internal fun nearestNode(point: Coordinates, cost: FloatArray, maxMeters: Double = SNAP_METERS): Int? {
        val cy = floor(point.latitude / CELL_DEGREES).toLong()
        val cx = floor(point.longitude / CELL_DEGREES).toLong()
        var best: Int? = null
        var bestMeters = maxMeters
        for (dy in -1L..1L) for (dx in -1L..1L) {
            val nodes = cellIndex[cellKey(cy + dy, cx + dx)] ?: continue
            for (node in nodes) {
                val meters = metersBetween(point.latitude, point.longitude, latDeg(node), lonDeg(node))
                if (meters < bestMeters && hasExit(node, cost)) {
                    bestMeters = meters
                    best = node
                }
            }
        }
        return best
    }

    /**
     * A* sobre los tramos de [start] a [goal] con el coste [cost] (más
     * [turn] al pasar de un tramo a otro). [heuristicSpeed]: coste por metro
     * más bajo posible, para la estimación. Devuelve los tramos, o null.
     */
    internal fun search(
        start: Int,
        goal: Int,
        cost: FloatArray,
        costPerMeter: Double,
        turn: (from: Int, to: Int) -> Double = { _, _ -> 0.0 },
    ): IntArray? {
        val goalLat = latDeg(goal)
        val goalLon = lonDeg(goal)
        fun heuristic(node: Int) = (metersBetween(latDeg(node), lonDeg(node), goalLat, goalLon) * costPerMeter).toFloat()

        val best = FloatArray(edgeCount) { Float.MAX_VALUE }
        val parent = IntArray(edgeCount) { -1 }
        val done = BooleanArray(edgeCount)
        val queue = java.util.PriorityQueue<Long>(1024)
        // En la cola va (coste estimado, tramo) en un Long: sin objetos por cada entrada.
        fun push(edge: Int, priority: Float) = queue.add((priority.toRawBits().toLong() shl 32) or edge.toLong())

        for (e in firstEdge[start] until firstEdge[start + 1]) {
            if (cost[e] == Float.POSITIVE_INFINITY) continue
            best[e] = cost[e]
            push(e, best[e] + heuristic(edgeTo[e]))
        }
        while (queue.isNotEmpty()) {
            val edge = (queue.poll() and 0xFFFFFFFFL).toInt()
            if (done[edge]) continue
            done[edge] = true
            val node = edgeTo[edge]
            if (node == goal) {
                val path = ArrayList<Int>()
                var e = edge
                while (e >= 0) {
                    path += e
                    e = parent[e]
                }
                return path.reversed().toIntArray()
            }
            val from = edgeFrom[edge]
            for (next in firstEdge[node] until firstEdge[node + 1]) {
                if (cost[next] == Float.POSITIVE_INFINITY) continue
                val target = edgeTo[next]
                if (target == from && edgeWay[next] == edgeWay[edge]) continue // sin dar media vuelta
                val candidate = best[edge] + cost[next] + turn(edge, next).toFloat()
                if (candidate < best[next]) {
                    best[next] = candidate
                    parent[next] = edge
                    push(next, candidate + heuristic(target))
                }
            }
        }
        return null
    }

    companion object {
        const val YES_BICYCLE = 1
        const val NO_CYCLEWAY = 2
        const val ONEWAY = 4
        const val BIDIR_BICYCLE = 8
        const val ONEDIR_BICYCLE = 16
        const val PRIVATE = 32
        const val NO_BICYCLE = 64
        const val NO_FOOT = 128

        /** Una estación, una parada o un portal está a pocos metros de alguna vía. */
        const val SNAP_METERS = 250.0
        private const val CELL_DEGREES = 0.003 // ~330 m × 250 m

        private const val VERSION = 2

        /** Ni a pie ni en bici: autovías (en España). */
        private val noFoot = setOf("trunk", "trunk_link")

        /** A pie, cuánto "cuesta" cada metro según la vía: escaleras y caminos de tierra, algo más. */
        private fun walkFactor(highway: String, surface: Int): Double = when {
            highway == "steps" -> 1.6
            highway in setOf("track", "path", "bridleway") && surface != 1 && surface != 2 -> 1.25
            else -> 1.0
        }

        /** Lee el fichero de tools/street_graph.py. Falla con [IllegalArgumentException] si no es válido. */
        fun read(bytes: ByteArray): StreetGraph {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { buffer.get(it) }
            require(String(magic, Charsets.US_ASCII) == "ZMBG") { "No es una red de calles" }
            val version = buffer.short.toInt()
            require(version == VERSION) { "Versión $version no soportada" }
            buffer.long // fecha de los datos (sólo informativa)
            buffer.string() // fuente y licencia
            val highways = Array(buffer.get().toInt() and 0xFF) { buffer.string() }
            val nodes = buffer.int
            val lat = IntArray(nodes) { buffer.int }
            val lon = IntArray(nodes) { buffer.int }
            val ways = buffer.int

            // Primero se leen las vías y se cuentan los tramos de cada nodo; luego se colocan.
            val wayHighway = Array(ways) { "" }
            val wayNodes = arrayOfNulls<IntArray>(ways)
            val bikeSpeed = arrayOfNulls<BikeModel.Speed>(ways)
            val bikeOneWay = BooleanArray(ways)
            val walk = DoubleArray(ways) // 0: no se puede andar
            val outCount = IntArray(nodes + 1)
            for (way in 0 until ways) {
                val highway = highways[buffer.get().toInt() and 0xFF]
                val flags = buffer.get().toInt() and 0xFF
                val surface = buffer.get().toInt() and 0xFF
                val count = buffer.varint()
                var previous = 0
                val list = IntArray(count) {
                    val raw = buffer.varint()
                    previous += (raw ushr 1) xor -(raw and 1)
                    previous
                }
                wayHighway[way] = highway
                wayNodes[way] = list
                if (flags and NO_BICYCLE == 0) bikeSpeed[way] = BikeModel.speed(highway, flags, surface)
                bikeOneWay[way] = BikeModel.isOneWay(flags)
                if (flags and (NO_FOOT or PRIVATE) == 0 && highway !in noFoot) walk[way] = walkFactor(highway, surface)
                val forward = bikeSpeed[way] != null || walk[way] > 0
                val backward = (bikeSpeed[way] != null && !bikeOneWay[way]) || walk[way] > 0
                for (i in 0 until count - 1) {
                    if (forward) outCount[list[i]]++
                    if (backward) outCount[list[i + 1]]++
                }
            }
            val firstEdge = IntArray(nodes + 1)
            for (n in 0 until nodes) firstEdge[n + 1] = firstEdge[n] + outCount[n]
            val total = firstEdge[nodes]
            val edgeTo = IntArray(total)
            val edgeFrom = IntArray(total)
            val edgeMeters = FloatArray(total)
            val edgeWeight = FloatArray(total)
            val edgeEta = FloatArray(total)
            val edgeWalk = FloatArray(total)
            val edgeWay = IntArray(total)
            val fill = firstEdge.copyOf(nodes)
            fun add(from: Int, to: Int, way: Int, bike: BikeModel.Speed?, walkFactor: Double) {
                val meters = metersBetween(lat[from] / 1e6, lon[from] / 1e6, lat[to] / 1e6, lon[to] / 1e6)
                val e = fill[from]++
                edgeTo[e] = to
                edgeFrom[e] = from
                edgeMeters[e] = meters.toFloat()
                edgeWeight[e] = bike?.let { (meters / (it.weight / 3.6)).toFloat() } ?: Float.POSITIVE_INFINITY
                edgeEta[e] = bike?.let { (meters / (it.eta / 3.6)).toFloat() } ?: Float.POSITIVE_INFINITY
                edgeWalk[e] = if (walkFactor > 0) (meters * walkFactor).toFloat() else Float.POSITIVE_INFINITY
                edgeWay[e] = way
            }
            for (way in 0 until ways) {
                val list = wayNodes[way]!!
                val bike = bikeSpeed[way]
                if (bike == null && walk[way] == 0.0) continue
                val backBike = bike?.takeIf { !bikeOneWay[way] }
                for (i in 0 until list.size - 1) {
                    add(list[i], list[i + 1], way, bike, walk[way])
                    if (backBike != null || walk[way] > 0) add(list[i + 1], list[i], way, backBike, walk[way])
                }
            }
            return StreetGraph(lat, lon, firstEdge, edgeTo, edgeFrom, edgeMeters, edgeWeight, edgeEta, edgeWalk, edgeWay, wayHighway)
                .also { it.buildIndex() }
        }

        private fun ByteBuffer.string(): String {
            val length = short.toInt() and 0xFFFF
            val bytes = ByteArray(length).also { get(it) }
            return String(bytes, Charsets.UTF_8)
        }

        private fun ByteBuffer.varint(): Int {
            var result = 0
            var shift = 0
            while (true) {
                val byte = get().toInt() and 0xFF
                result = result or ((byte and 0x7F) shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
        }

        /** Distancia en metros (equirectangular: sobra para tramos de calle). */
        internal fun metersBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val x = Math.toRadians(lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
            val y = Math.toRadians(lat2 - lat1)
            return kotlin.math.sqrt(x * x + y * y) * 6_371_000.0
        }
    }
}
