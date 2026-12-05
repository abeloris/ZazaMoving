package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiziPickupTest {
    // Una calle recta hacia el este: ~84 m por cada 0.001º de longitud.
    private fun p(east: Int) = Coordinates(41.65, -0.90 + east * 0.001)

    private fun leg(mode: LegMode, from: Int, to: Int, toName: String, bizi: String? = null, fromBizi: String? = null) = Leg(
        mode = mode, from = LegPlace("x$from", p(from), fromBizi), to = LegPlace(toName, p(to), bizi), startMillis = 0, endMillis = 600_000,
        distanceMeters = null, line = null, headsign = null, intermediateStops = 0, realTime = false, shape = (from..to).map { p(it) },
    )

    private fun station(id: String, east: Int, bikes: Int, inService: Boolean = true) =
        BiziStation(StopKey(TransportMode.BIZI, id), id, "E$id", p(east), bikes, 10, inService, null)

    // Andar 0→4 hasta la estación 4, bici 4→20, andar 20→21.
    private val trip = Journey(
        listOf(
            leg(LegMode.WALK, 0, 4, "Salida", bizi = "4"),
            leg(LegMode.BIZI, 4, 20, "Llegada", bizi = "20", fromBizi = "4"),
            leg(LegMode.WALK, 20, 21, "Destino"),
        ),
    )

    @Test
    fun `sin bicis o fuera de servicio hay que buscar otra`() {
        assertTrue(BiziPickup.needsAlternative(station("4", 4, 0)))
        assertTrue(BiziPickup.needsAlternative(station("4", 4, 1)))
        assertTrue(BiziPickup.needsAlternative(station("4", 4, 9, inService = false)))
        assertFalse(BiziPickup.needsAlternative(station("4", 4, 2)))
    }

    @Test
    fun `elige la cercana con bicis, sin irse lejos ni hacia atras`() {
        val stations = listOf(
            station("4", 4, 0),
            station("3", 3, 2), // pocas bicis
            station("6", 6, 8), // un poco más allá, hacia donde se va
            station("2", 2, 8), // igual de cerca pero hacia atrás
            station("30", 30, 20), // demasiado lejos
        )
        val alt = BiziPickup.alternative(stations, walker = p(4), planned = p(4), dropOff = p(20), exclude = setOf("4"))
        assertEquals("6", alt!!.key.apiId)
        assertNull(BiziPickup.alternative(listOf(station("30", 30, 20)), p(4), p(4), p(20), emptySet()))
    }

    @Test
    fun `cambia el viaje para coger la bici en la otra`() {
        val changed = BiziPickup.redirect(trip, 0, station("6", 6, 8), walker = p(2))
        assertEquals("6", changed.legs[0].to.biziNumber)
        assertEquals(p(6), changed.legs[0].shape.last())
        assertEquals(p(0), changed.legs[0].shape.first())
        assertEquals("6", changed.legs[1].from.biziNumber)
        assertEquals(p(6), changed.legs[1].shape.first())
        assertEquals(p(20), changed.legs[1].shape.last())
        // El trazado en bici empieza donde se une, sin volver a la estación vieja.
        assertTrue(changed.legs[1].shape.drop(1).none { it.longitude < p(6).longitude - 1e-9 })
        assertEquals("Destino", changed.legs[2].to.name)
    }
}
