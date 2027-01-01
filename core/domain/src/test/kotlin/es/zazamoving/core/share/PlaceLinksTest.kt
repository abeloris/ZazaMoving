package es.zazamoving.core.share

import es.zazamoving.core.geo.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceLinksTest {
    private val pilar = Coordinates(41.65681, -0.87862)

    @Test
    fun `geo uri con nombre que entiende cualquier app de mapas`() {
        assertEquals("geo:41.656810,-0.878620?q=41.656810,-0.878620(Caf%C3%A9%20Levante)", PlaceLinks.geoUri(pilar, "Café Levante"))
    }

    @Test
    fun `google maps busca el comercio por nombre y direccion`() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=Mercadona%2C%20Plaza%20de%20Roma%2C%20Delicias%2C%20Zaragoza",
            PlaceLinks.googleMaps(pilar, "Mercadona", "Plaza de Roma · Delicias"),
        )
        assertEquals("https://www.google.com/maps/search/?api=1&query=41.656810%2C-0.878620", PlaceLinks.googleMaps(pilar, "", ""))
    }

    @Test
    fun `lo compartido por la app lo vuelve a entender la app`() {
        val shared = SharedLocationParser.parse(PlaceLinks.shareText(pilar, "Pilar")) as SharedLocation.Point
        assertEquals(41.65681, shared.position.latitude, 1e-5)
        assertEquals("Pilar", shared.name)
        assertEquals("https://www.openstreetmap.org/node/1", PlaceLinks.openStreetMap(pilar, "node/1"))
    }
}
