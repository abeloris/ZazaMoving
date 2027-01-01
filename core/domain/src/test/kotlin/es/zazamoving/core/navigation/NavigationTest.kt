package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyCodec
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {
    // Una calle recta hacia el este: ~84 m por cada 0.001º de longitud a esta latitud.
    private fun p(east: Int) = Coordinates(41.65, -0.90 + east * 0.001)
    private fun place(name: String, east: Int, bizi: String? = null) = LegPlace(name, p(east), bizi)

    private fun leg(mode: LegMode, from: Int, to: Int, start: Long, stops: List<LegPlace> = emptyList(), toName: String = "x$to", bizi: String? = null) = Leg(
        mode = mode, from = place("x$from", from), to = place(toName, to, bizi), startMillis = start, endMillis = start + 600_000,
        distanceMeters = null, line = if (mode == LegMode.BUS) "35" else null, headsign = null, intermediateStops = stops.size,
        realTime = false, shape = (from..to).map { p(it) }, stops = stops,
    )

    // Andar 0→2, bus 2→10 (paradas en 4, 6, 8), andar 10→11.
    private val busTrip = Journey(
        listOf(
            leg(LegMode.WALK, 0, 2, 0),
            leg(LegMode.BUS, 2, 10, 600_000, listOf(place("P4", 4), place("P6", 6), place("P8", 8)), toName = "Bajada"),
            leg(LegMode.WALK, 10, 11, 1_200_000),
        ),
    )

    @Test
    fun `sigue el viaje en bus parada a parada`() {
        var progress = NavigationTracker.progress(busTrip, p(1), 0, null)
        assertEquals(0, progress.legIndex)
        assertEquals(NavPhase.WALKING, progress.phase)

        progress = NavigationTracker.progress(busTrip, p(2), 0, progress)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.WAITING, progress.phase)
        assertEquals(4, progress.stopsLeft)

        progress = NavigationTracker.progress(busTrip, p(5), 0, progress)
        assertEquals(NavPhase.RIDING, progress.phase)
        assertEquals(listOf("P6", "P8", "Bajada"), progress.upcomingStops.map { it.name })

        progress = NavigationTracker.progress(busTrip, p(10), 0, progress)
        assertEquals(2, progress.legIndex)
        assertEquals(NavPhase.WALKING, progress.phase)

        progress = NavigationTracker.progress(busTrip, p(11), 0, progress)
        assertEquals(NavPhase.ARRIVED, progress.phase)
    }

    @Test
    fun `no retrocede de tramo por un salto del gps`() {
        var progress = NavigationTracker.progress(busTrip, p(2), 0, null)
        progress = NavigationTracker.progress(busTrip, p(6), 0, progress)
        assertEquals(1, progress.legIndex)
        progress = NavigationTracker.progress(busTrip, p(1), 0, progress)
        assertEquals(1, progress.legIndex)
    }

    @Test
    fun `un salto suelto a otro tramo necesita una segunda lectura`() {
        // De andar (0→2) a un punto sobre el bus lejos del final del tramo a pie.
        val start = NavigationTracker.progress(busTrip, p(0), 0, null)
        val jump = Coordinates(41.65, -0.90 + 0.0055) // en el bus, a ~290 m de la parada
        val once = NavigationTracker.progress(busTrip, jump, 0, start)
        assertEquals(0, once.legIndex)
        assertEquals(1, once.pendingLeg)
        val twice = NavigationTracker.progress(busTrip, jump, 0, once)
        assertEquals(1, twice.legIndex)
        assertEquals(NavPhase.RIDING, twice.phase)
    }

    @Test
    fun `llegar al destino por otro camino tambien es llegar`() {
        var progress = NavigationTracker.progress(busTrip, p(2), 0, null)
        progress = NavigationTracker.progress(busTrip, p(11), 0, progress)
        assertEquals(NavPhase.ARRIVED, progress.phase)
    }

    @Test
    fun `sin posicion no da el tramo por acabado justo a su hora`() {
        val riding = NavigationTracker.progress(busTrip, p(5), 700_000, NavigationTracker.progress(busTrip, p(2), 0, null))
        // El bus debía llegar a los 1 200 000 ms; dos minutos después, sin GPS, se sigue en el bus.
        val late = NavigationTracker.progress(busTrip, null, 1_320_000, riding)
        assertEquals(1, late.legIndex)
        assertEquals(NavPhase.RIDING, late.phase)
    }

    @Test
    fun `sin posicion se guia por la hora`() {
        val progress = NavigationTracker.progress(busTrip, null, 700_000, null)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.RIDING, progress.phase)
    }

    private fun station(id: String, east: Int, docks: Int, number: String = id) =
        BiziStation(StopKey(TransportMode.BIZI, id), number, "E$id", p(east), 5, docks, true, null)

    private val bikeTrip = Journey(
        listOf(
            leg(LegMode.BIZI, 0, 10, 0, toName = "Llegada", bizi = "10"),
            leg(LegMode.WALK, 10, 12, 600_000, toName = "Destino"),
        ),
    )

    @Test
    fun `en bici cambia a pedaleando al alejarse de la estacion`() {
        assertEquals(NavPhase.UNLOCKING, NavigationTracker.progress(bikeTrip, p(0), 0, null).phase)
        assertEquals(NavPhase.CYCLING, NavigationTracker.progress(bikeTrip, p(3), 0, null).phase)
    }

    @Test
    fun `busca otra estacion si la de llegada se queda sin anclajes`() {
        val full = station("10", 10, 0)
        assertTrue(BiziRedirect.needsAlternative(full))
        val near = station("11", 11, 6)
        val far = station("30", 30, 20)
        val alt = BiziRedirect.alternative(listOf(full, near, far), p(8), BiziRedirect.finalDestination(bikeTrip, 0), setOf("10"))
        assertEquals("11", alt!!.key.apiId)

        val changed = BiziRedirect.redirect(bikeTrip, 0, alt, p(8))
        assertEquals("11", changed.legs[0].to.biziNumber)
        assertEquals(p(11), changed.legs[0].to.position)
        assertEquals(p(11), changed.legs[1].from.position)
        assertEquals("Destino", changed.legs[1].to.name)
    }

    @Test
    fun `guarda y recupera el viaje con sus paradas`() {
        val text = JourneyCodec.encode(busTrip, "Casa", navigating = true)
        val back = JourneyCodec.decode(text)
        assertNotNull(back)
        back!!
        assertEquals(busTrip, back.journey)
        assertEquals("Casa", back.destination)
        assertTrue(back.navigating)
    }
}
