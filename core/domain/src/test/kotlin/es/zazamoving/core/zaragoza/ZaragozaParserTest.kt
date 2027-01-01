package es.zazamoving.core.zaragoza

import es.zazamoving.core.DataError
import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaragozaParserTest {
    private val parser = ZaragozaParser

    private fun <T> Outcome<T>.ok(): T = (this as? Outcome.Success)?.value ?: error("se esperaba éxito: $this")

    @Test
    fun `lee las estaciones Bizi reales`() {
        val page = parser.parseBiziStations(Fixtures.text("bizi_estaciones.json")).ok()
        assertEquals(3, page.items.size)
        assertEquals(276, page.totalCount)
        val first = page.items.first()
        assertEquals(TransportMode.BIZI, first.mode)
        assertTrue(first.number!!.all { it.isDigit() })
        assertTrue(first.position.latitude in 41.5..41.8)
        assertTrue(first.position.longitude in -1.1..-0.7)
        assertTrue(first.bikesAvailable >= 0 && first.docksAvailable >= 0)
    }

    @Test
    fun `separa número y nombre del título Bizi`() {
        assertEquals("193" to "Pza. La Ermita", ZaragozaParser.splitBiziTitle("193- Pza. La Ermita"))
        assertEquals(null to "Sin número", ZaragozaParser.splitBiziTitle("Sin número"))
    }

    @Test
    fun `lee los postes de autobús y sus líneas`() {
        val page = parser.parseBusStops(Fixtures.text("bus_postes.json")).ok()
        assertEquals(3, page.items.size)
        assertEquals(103, page.nextStart())
        val stop = page.items.first { it.key.apiId == "tuzsa-544" }
        assertEquals("544", stop.number)
        assertEquals("Av. Juan Pablo Ii / Centro Comercial", stop.name)
        assertEquals(listOf("N4", "53"), stop.lines)
    }

    @Test
    fun `título de poste`() {
        val t = BusStopTitle.parse("(688) P. Reyes De Aragón N.º 24 Líneas: 58")
        assertEquals("688", t.number)
        assertEquals("P. Reyes De Aragón N.º 24", t.name)
        assertEquals(listOf("58"), t.lines)
    }

    @Test
    fun `lee las paradas de tranvía con sus llegadas`() {
        val stops = parser.parseTramStops(Fixtures.text("tranvia_paradas.json")).ok().items
        assertEquals(2, stops.size)
        assertEquals("Avenida de la Academia", stops.first().name)
        assertEquals(listOf("L1"), stops.first().lines)

        val arrivals = parser.parseTramArrivals("202", Fixtures.text("tranvia_parada_202.json")).ok()
        assertEquals(2, arrivals.arrivals.size)
        assertEquals(ArrivalEstimate.InMinutes(5), arrivals.arrivals.first().estimate)
        assertEquals(java.time.LocalDateTime.parse("2026-11-28T19:08:01"), arrivals.updatedAt)
        // Sólo los avisos reales: los fijos (que empiezan por ".") no.
        assertTrue(arrivals.messages.first().startsWith("POR MANIFESTACION"))
        assertTrue(arrivals.messages.none { it.startsWith(".") || "QR" in it })
    }

    @Test
    fun `detecta el error del portal cuando Avanza no responde`() {
        val outcome = parser.parseBusArrivals("tuzsa-688", Fixtures.text("bus_poste_error.json"))
        val error = (outcome as Outcome.Failure).error
        assertTrue(error is DataError.UpstreamUnavailable)
    }

    @Test
    fun `lee los tiempos de un poste desde la API municipal`() {
        val body = """
            {"id":"tuzsa-688","title":"(688) P. Reyes De Aragón Líneas: 58",
             "destinos":[{"linea":"58","destino":"FUENTE JUNQUERA,","primero":"5 minutos.","segundo":"Sin estimacin."}]}
        """.trimIndent()
        val arrivals = parser.parseBusArrivals("tuzsa-688", body).ok().arrivals
        assertEquals(2, arrivals.size)
        assertEquals("Fuente Junquera", arrivals[0].destination)
        assertEquals(ArrivalEstimate.InMinutes(5), arrivals[0].estimate)
        assertTrue(arrivals[1].estimate is ArrivalEstimate.NoEstimate)
    }

    @Test
    fun `JSON roto es MalformedResponse`() {
        val error = (parser.parseBiziStations("<html>") as Outcome.Failure).error
        assertTrue(error is DataError.MalformedResponse)
    }

    @Test
    fun `nombres en mayúsculas se embellecen`() {
        assertEquals("Avenida de la Academia", ZaragozaParser.prettifyUpperCase("AVENIDA DE LA ACADEMIA"))
        assertEquals("Ya Bien", ZaragozaParser.prettifyUpperCase("Ya Bien"))
    }
}
