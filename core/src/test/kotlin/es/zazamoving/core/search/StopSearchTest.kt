package es.zazamoving.core.search

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopSearchTest {
    private val pilar = Coordinates(41.6563, -0.8780)
    private val bus = BusStop(StopKey(TransportMode.BUS, "tuzsa-688"), "688", "P. Reyes De Aragón", Coordinates(41.627, -0.907), listOf("58"))
    private val tram = TramStop(StopKey(TransportMode.TRAM, "202"), "Parque Goya", Coordinates(41.6867, -0.8787), listOf("L1"))
    private val all = listOf(bus, tram)

    @Test
    fun `busca sin tildes ni mayúsculas`() {
        assertEquals(listOf(bus), StopSearch.search(all, "reyes aragon", TransportMode.entries.toSet(), null).map { it.stop })
    }

    @Test
    fun `busca por número de poste y por línea`() {
        assertEquals(bus, StopSearch.search(all, "688", TransportMode.entries.toSet(), null).first().stop)
        assertEquals(tram, StopSearch.search(all, "l1", TransportMode.entries.toSet(), null).first().stop)
    }

    @Test
    fun `respeta los modos activos y ordena por distancia`() {
        assertTrue(StopSearch.search(all, "", setOf(TransportMode.BIZI), pilar).isEmpty())
        val sorted = StopSearch.search(all, "", TransportMode.entries.toSet(), pilar)
        assertEquals(tram, sorted.first().stop) // Parque Goya está más cerca del Pilar
    }

    @Test
    fun `distancia haversine razonable`() {
        // Pilar ↔ Parque Goya ≈ 3,4 km
        val d = pilar.distanceTo(tram.position)
        assertTrue(d in 3_200.0..3_600.0)
    }

    @Test
    fun `StopKey ida y vuelta`() {
        assertEquals(bus.key, StopKey.decode(bus.key.encode()))
        assertEquals(null, StopKey.decode("basura"))
    }
}
