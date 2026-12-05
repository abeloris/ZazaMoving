package es.zazamoving.core.zaragoza

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.ArrivalSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvanzaParserTest {
    @Test
    fun `lee la tabla real de Avanza del poste 2`() {
        val html = AvanzaParser.decode(Fixtures.bytes("avanza_poste_2.html"))
        val result = (AvanzaParser.parse("tuzsa-2", html) as Outcome.Success).value
        assertEquals(ArrivalSource.AVANZA_WEB, result.source)
        assertEquals(listOf("21", "21", "53", "53"), result.arrivals.map { it.line })
        assertEquals("Miralbueno", result.arrivals.first().destination)
        assertEquals(ArrivalEstimate.InMinutes(7), result.arrivals.first().estimate)
        assertTrue(result.arrivals.all { it.accessible == true })
        assertEquals(listOf(6, 7, 17, 28), result.sorted().map { (it.estimate as ArrivalEstimate.InMinutes).minutes })
    }

    @Test
    fun `decodifica latin-1 si no es UTF-8`() {
        val latin1 = "Estimación".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Estimación", AvanzaParser.decode(latin1))
    }

    @Test
    fun `textos de llegada`() {
        assertEquals(ArrivalEstimate.InMinutes(1), ArrivalText.parse("1 minuto."))
        assertEquals(ArrivalEstimate.AtStop, ArrivalText.parse("En la parada."))
        assertTrue(ArrivalText.parse("Sin estimacin.") is ArrivalEstimate.NoEstimate)
    }
}
