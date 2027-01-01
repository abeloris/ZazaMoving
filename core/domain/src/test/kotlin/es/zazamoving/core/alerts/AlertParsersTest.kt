package es.zazamoving.core.alerts

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertParsersTest {

    private val known = setOf("21", "22", "23", "28", "32", "35", "36", "39", "50", "Ci1", "Ci3", "N4", "C1")

    @Test
    fun `lee las alteraciones reales de Avanza`() {
        val alerts = (AvanzaAlertsParser.parse(Fixtures.text("avanza_alteraciones.xml"), known) as Outcome.Success).value
        assertEquals(4, alerts.size)
        val christmas = alerts[1]
        assertEquals("Encendido navideño – corte C/ Don Jaime y Pº Independencia", christmas.title)
        assertEquals(listOf("32", "35", "36", "39", "28"), christmas.lines)
        assertTrue(christmas.url!!.startsWith("https://zaragoza.avanzagrupo.com/"))
        assertNotNull(christmas.publishedAt)
        assertFalse("sin el pie de WordPress", christmas.body.contains("apareció primero"))
        assertFalse("sin etiquetas", christmas.body.contains("<"))
        assertEquals(listOf("22", "32"), alerts[2].lines)
        assertEquals(listOf("50"), alerts[3].lines)
        assertTrue(alerts.all { it.source == AlertSource.BUS && it.id.startsWith("bus:") })
    }

    @Test
    fun `saca las lineas de frases de Avanza`() {
        assertEquals(listOf("32", "35"), AlertText.lines("Posible línea afectada : 32 y 35."))
        assertEquals(listOf("32", "35", "36", "39"), AlertText.lines("las Líneas 32, 35, 36 y 39 circularán por Muel"))
        assertEquals(listOf("36"), AlertText.lines("a Echegaray la L.36; a Miguel Servet"))
        assertEquals(listOf("21", "22", "23"), AlertText.lines("Líneas afectadas: 21, 22, 23"))
        assertEquals(listOf("Ci1", "N4"), AlertText.lines("LÍNEAS ci1 y N4"))
        assertEquals(emptyList<String>(), AlertText.lines("desde el 26 de mayo a las 9:30 horas"))
        // Con las líneas conocidas, lo que no es línea se descarta.
        assertEquals(listOf("32"), AlertText.lines("Líneas 32 y 99", setOf("32")))
    }

    @Test
    fun `html a texto`() {
        assertEquals(
            "Línea 32\n• Parada uno\n• Parada dos\nFin & más",
            AlertText.fromHtml("<p><strong>Línea 32</strong></p><ul><li>Parada uno</li><li>Parada dos</li></ul><p>Fin &amp; m&aacute;s</p>"),
        )
        assertEquals("Pº – “a”", AlertText.decodeEntities("P&#186; &#8211; &#x201C;a&#x201D;"))
    }

    @Test
    fun `junta los avisos del tranvia de todas las paradas`() {
        val alerts = (TramAlertsParser.parse(Fixtures.text("tranvia_paradas_aviso.json")) as Outcome.Success).value
        assertEquals(1, alerts.size)
        val alert = alerts.single()
        assertTrue(alert.title.startsWith("Servicio interrumpido entre plaza"))
        assertTrue(alert.title.endsWith("TR"))
        assertEquals(3, alert.stops.size)
        assertEquals(listOf("L1"), alert.lines)
    }

    @Test
    fun `aviso real de un panel del tranvia, sin los textos fijos`() {
        val alerts = (TramAlertsParser.parse(Fixtures.text("tranvia_paradas.json")) as Outcome.Success).value
        assertEquals(1, alerts.size)
        assertEquals("Por manifestacion, servicio interrumpido entre gran via y cesar augusto", alerts.single().title)
        assertEquals(listOf("Avenida de la Academia", "Juslibol"), alerts.single().stops)
    }
}
