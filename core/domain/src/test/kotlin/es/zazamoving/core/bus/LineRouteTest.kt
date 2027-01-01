package es.zazamoving.core.bus

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import es.zazamoving.core.zaragoza.ZaragozaParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LineRouteTest {

    @Test
    fun `recorrido de una linea rural del portal`() {
        val route = (LineRouteParser.parse(Fixtures.text("linea_501R1.json"), "501") as Outcome.Success).value!!
        assertEquals("501", route.line)
        assertTrue(route.rural)
        assertEquals(2, route.shapes.size)
        assertTrue(route.shapes.all { it.size > 10 })
        assertEquals(listOf("303", "304", "305", "306"), route.stops.take(4))
        // Zaragoza, no el golfo de Guinea: [lon, lat] bien leído.
        assertEquals(41.6, route.shapes.first().first().latitude, 0.2)
    }

    @Test
    fun `recorrido de una linea urbana de la red incluida`() {
        val file = java.io.File("../../app/src/main/assets/bus/network.json")
        val network = (BusNetwork.parse(file.readText()) as Outcome.Success).value
        val route = LineRoute.fromNetwork(network, "35")!!
        assertEquals("445C9F", route.color)
        assertEquals("Parque Goya", route.headsigns.first())
        assertTrue("Seminario" in route.headsigns)
        assertTrue(route.shapes.size in 2..8)
        assertTrue(route.stops.size > 30)
        assertEquals(route.stops, route.stops.distinct())
        assertEquals("Ci1", LineRoute.fromNetwork(network, "ci1")!!.line)
        assertNull(LineRoute.fromNetwork(network, "501"))
    }

    @Test
    fun `sin trazado es null, no un error`() {
        assertNull((LineRouteParser.parse("", "TRA") as Outcome.Success).value)
        assertNull((LineRouteParser.parse("""{"result":[]}""", "TRA") as Outcome.Success).value)
    }

    @Test
    fun `nombres de la linea en el portal`() {
        assertEquals(listOf("Ci1", "CI1"), LineRoute.apiIds("Ci1"))
        assertEquals(listOf("501", "501R1"), LineRoute.apiIds("501"))
        assertEquals(listOf("35"), LineRoute.apiIds("35"))
        assertTrue(LineRoute.isRural("604"))
        assertTrue(!LineRoute.isRural("N4") && !LineRoute.isRural("60"))
    }

    @Test
    fun `todos los tiempos del tranvia de una vez`() {
        val board = (ZaragozaParser.parseTramBoard(Fixtures.text("tranvia_paradas.json")) as Outcome.Success).value
        assertTrue(board.isNotEmpty())
        assertTrue(board.all { it.key.apiId.isNotEmpty() && it.updatedAt != null })
        assertTrue(board.any { it.arrivals.isNotEmpty() })
    }
}
