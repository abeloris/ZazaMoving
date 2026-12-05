package es.zazamoving.core.geocode

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoisTest {
    @Test
    fun `lee los sitios cercanos de Photon con su id de OSM`() {
        val pois = (Pois.parseNearby(Fixtures.text("photon_pois.json")) as Outcome.Success).value
        assertEquals(4, pois.size)
        val orange = pois.first()
        assertEquals("node/4533615307", orange.osmRef)
        assertEquals("Orange", orange.name)
        assertEquals("Telefonía", PoiCategory.label(orange.key, orange.value))
        assertTrue(pois.any { it.address == "Plaza de España 6" })
    }

    @Test
    fun `lee horario, telefono y accesibilidad de Nominatim`() {
        val details = (Pois.parseDetails(Fixtures.text("nominatim_lookup.json")) as Outcome.Success).value
        assertEquals("+34 976 30 12 71", details.phone)
        assertEquals("asian", details.cuisine)
        assertEquals(true, details.wheelchair)
    }

    @Test
    fun `busqueda de Nominatim con nombre, detalle e id de OSM`() {
        val results = (Pois.parseSearch(Fixtures.text("nominatim_search.json")) as Outcome.Success).value
        val first = results.first()
        assertEquals("Centro Cívico Delicias", first.name)
        assertEquals("Calle Alfamén · La Almozara", first.detail)
        assertEquals("way/444450981", first.osmRef)
    }

    @Test
    fun `horario de OSM en castellano`() {
        assertEquals("L-V 09:00-14:00 · S cerrado", Pois.readableHours("Mo-Fr 09:00-14:00; Sa off"))
        assertEquals("https://nominatim.openstreetmap.org/lookup?osm_ids=N1&format=jsonv2&extratags=1&addressdetails=0", Pois.detailsUrl("node/1"))
        assertEquals("Sitio", PoiCategory.label("man_made", "x"))
    }
}
