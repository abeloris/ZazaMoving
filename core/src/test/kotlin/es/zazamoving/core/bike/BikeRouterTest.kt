package es.zazamoving.core.bike

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.streets.StreetGraph
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeRouterTest {
    private val highways = listOf("primary", "cycleway", "residential", "footway", "trunk")

    private class Way(val highway: String, val flags: Int, val nodes: List<Int>, val surface: Int = 0)

    /** Un graph.bin como el de tools/street_graph.py. */
    private fun graph(points: List<Coordinates>, ways: List<Way>): StreetGraph {
        val out = ByteArrayOutputStream()
        fun buf(size: Int, fill: ByteBuffer.() -> Unit) = out.write(ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array())
        fun string(s: String) { val b = s.toByteArray(); buf(2) { putShort(b.size.toShort()) }; out.write(b) }
        fun varint(value: Int) { var v = value; while (true) { val b = v and 0x7F; v = v ushr 7; if (v != 0) out.write(b or 0x80) else { out.write(b); return } } }
        out.write("ZMBG".toByteArray()); buf(2) { putShort(2) }; buf(8) { putLong(0) }; string("test")
        out.write(highways.size); highways.forEach { string(it) }
        buf(4) { putInt(points.size) }
        points.forEach { p -> buf(4) { putInt((p.latitude * 1e6).toInt()) } }
        points.forEach { p -> buf(4) { putInt((p.longitude * 1e6).toInt()) } }
        buf(4) { putInt(ways.size) }
        ways.forEach { w ->
            out.write(highways.indexOf(w.highway)); out.write(w.flags); out.write(w.surface)
            varint(w.nodes.size)
            var prev = 0
            w.nodes.forEach { n -> val d = n - prev; varint((d shl 1) xor (d shr 31)); prev = n }
        }
        return StreetGraph.read(out.toByteArray())
    }

    // 0 ---(avenida, 1 km recto)--- 1 ; 0 -- 2 -- 3 -- 1 por carril bici (~1,3 km)
    private val points = listOf(
        Coordinates(41.65, -0.90), Coordinates(41.65, -0.888),
        Coordinates(41.6535, -0.897), Coordinates(41.6535, -0.891),
    )

    @Test
    fun `prefiere el carril bici aunque sea algo mas largo`() {
        val g = graph(points, listOf(Way("primary", 0, listOf(0, 1)), Way("cycleway", 0, listOf(0, 2, 3, 1))))
        val route = BikeRouter(g).route(points[0], points[1])!!
        assertTrue(route.shape.contains(points[2]))
        assertTrue(route.meters > 1100)
    }

    @Test
    fun `una calle con carril pintado vale casi como un carril bici`() {
        // La avenida con cycleway=lane (marca "bici sí") ya gana al rodeo.
        val g = graph(points, listOf(Way("primary", StreetGraph.YES_BICYCLE, listOf(0, 1)), Way("cycleway", 0, listOf(0, 2, 3, 1))))
        val route = BikeRouter(g).route(points[0], points[1])!!
        assertEquals(4, route.shape.size) // inicio, nodo 0, nodo 1, fin
    }

    @Test
    fun `respeta el sentido unico y sus excepciones para bici`() {
        val back = graph(points, listOf(Way("residential", StreetGraph.ONEWAY, listOf(1, 0))))
        assertNull(BikeRouter(back).route(points[0], points[1]))
        val bidir = graph(points, listOf(Way("residential", StreetGraph.ONEWAY or StreetGraph.BIDIR_BICYCLE, listOf(1, 0))))
        assertTrue(BikeRouter(bidir).route(points[0], points[1]) != null)
    }

    @Test
    fun `en espana no se va por autovia`() {
        val g = graph(points, listOf(Way("trunk", 0, listOf(0, 1))))
        assertNull(BikeRouter(g).route(points[0], points[1]))
    }

    @Test
    fun `girar a la izquierda cuesta el doble que a la derecha`() {
        val left = BikeModel.turnPenalty("residential", "residential", 90.0)
        val right = BikeModel.turnPenalty("residential", "residential", -90.0)
        assertEquals(2.0, left / right, 0.001)
    }
}
