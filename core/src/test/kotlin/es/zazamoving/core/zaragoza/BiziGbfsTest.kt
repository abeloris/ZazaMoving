package es.zazamoving.core.zaragoza

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiziGbfsTest {
    private fun parse() = (
        BiziGbfs.parse(Fixtures.text("gbfs_station_information.json"), Fixtures.text("gbfs_station_status.json"))
            as Outcome.Success
        ).value

    @Test
    fun `une informacion y estado con los mismos ids que el portal`() {
        val stations = parse().associateBy { it.key.apiId }
        assertEquals(3, stations.size)
        val ermita = stations.getValue("279") // la misma que en bizi_estaciones.json del portal
        assertEquals("193", ermita.number)
        assertEquals("Pza. La Ermita", ermita.name)
        assertTrue(ermita.position.latitude in 41.5..41.8)
        assertTrue(ermita.lastUpdated!!.startsWith("2026-12-05T01:"))
    }

    @Test
    fun `una estacion que no admite devoluciones no esta en servicio`() {
        val stations = parse().associateBy { it.key.apiId }
        assertFalse(stations.getValue("34").inService)
        assertTrue(stations.getValue("2").inService)
    }

    @Test
    fun `un cuerpo vacio es un fallo, no una lista vacia`() {
        assertTrue(BiziGbfs.parse("", "") is Outcome.Failure)
    }
}
