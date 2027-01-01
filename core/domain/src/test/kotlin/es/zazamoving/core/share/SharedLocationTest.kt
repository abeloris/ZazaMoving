package es.zazamoving.core.share

import es.zazamoving.core.geo.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLocationTest {
    private fun point(text: String) = SharedLocationParser.parse(text) as SharedLocation.Point

    private fun assertNear(lat: Double, lon: Double, actual: Coordinates) {
        assertEquals(lat, actual.latitude, 1e-4)
        assertEquals(lon, actual.longitude, 1e-4)
    }

    @Test
    fun `enlaces de Organic Maps, con los vectores de sus propios tests`() {
        val p = point("ge0://Byqqqqqqqq/Name")
        assertNear(45.0, 0.0, p.position)
        assertEquals("Name", p.name)
        assertEquals("Super Poi", point("ge0://AwAAAAAAAA/Super_Poi").name)
        assertNear(45.0, 0.0, point("https://omaps.app/Byqqqqqqqq").position)
        assertNear(0.0, 0.0, point("ge0://AwAAAAAAAA/Super_Poi").position)
    }

    @Test
    fun `geo uri con y sin nombre, y con direccion`() {
        assertNear(41.6563, -0.878, point("geo:41.6563,-0.878").position)
        val named = point("geo:0,0?q=41.65,-0.88(Café Levante)")
        assertNear(41.65, -0.88, named.position)
        assertEquals("Café Levante", named.name)
        assertEquals(SharedLocation.Query("Calle Alfonso I, Zaragoza"), SharedLocationParser.parse("geo:0,0?q=Calle%20Alfonso%20I%2C%20Zaragoza"))
    }

    @Test
    fun `google maps prefiere la posicion del sitio a la de la vista`() {
        val p = point("https://www.google.com/maps/place/Bas%C3%ADlica+del+Pilar/@41.6567,-0.8790,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d41.65681!4d-0.87862")
        assertNear(41.65681, -0.87862, p.position)
        assertEquals("Basílica del Pilar", p.name)
        assertNear(41.6, -0.9, point("https://maps.google.com/?q=41.6,-0.9").position)
        assertNear(41.7, -0.8, point("https://www.google.com/maps/search/?api=1&query=41.7%2C-0.8").position)
    }

    @Test
    fun `texto compartido con nombre y enlace corto`() {
        val shared = SharedLocationParser.parse("Café Levante\nhttps://maps.app.goo.gl/AbCdEf123")
        assertEquals(SharedLocation.NeedsRedirect("https://maps.app.goo.gl/AbCdEf123"), shared)
    }

    @Test
    fun `openstreetmap y coordenadas sueltas`() {
        assertNear(41.65, -0.88, point("https://www.openstreetmap.org/?mlat=41.65&mlon=-0.88#map=17/41.65/-0.88").position)
        assertNear(41.66, -0.87, point("https://www.openstreetmap.org/#map=18/41.66/-0.87").position)
        val loose = point("Quedamos aquí: 41.6563, -0.8780")
        assertNear(41.6563, -0.878, loose.position)
        assertTrue(SharedLocationParser.parse("Plaza del Pilar") is SharedLocation.Query)
    }
}

class GoogleMapsCopyTest {
    @Test
    fun `lo que copia Google Maps al compartir se entiende`() {
        val p = SharedLocationParser.parse("geo:41.65123456,-0.87654321?q=41.65123456,-0.87654321") as SharedLocation.Point
        assertEquals(41.65123456, p.position.latitude, 1e-8)
        assertEquals(-0.87654321, p.position.longitude, 1e-8)
    }
}
