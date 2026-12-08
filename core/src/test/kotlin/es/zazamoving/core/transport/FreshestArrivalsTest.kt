package es.zazamoving.core.transport

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshestArrivalsTest {

    private val key = StopKey(TransportMode.TRAM, "202")

    private fun snapshot(time: String?, minutes: Int, stop: StopKey = key) = StopArrivals(
        stop,
        listOf(Arrival("L1", "Avenida Academia", ArrivalEstimate.InMinutes(minutes))),
        emptyList(),
        ArrivalSource.CITY_API,
        updatedAt = time?.let(LocalDateTime::parse),
    )

    @Test
    fun `descarta la respuesta del minuto anterior`() {
        val freshest = FreshestArrivals()
        assertFalse(freshest.isStale(snapshot("2026-11-29T23:36:01", 1)))
        assertTrue(freshest.isStale(snapshot("2026-11-29T23:35:01", 2)))
        assertEquals(1, (freshest.newest(key)!!.arrivals.first().estimate as ArrivalEstimate.InMinutes).minutes)
    }

    @Test
    fun `acepta la misma hora y las más nuevas`() {
        val freshest = FreshestArrivals()
        assertFalse(freshest.isStale(snapshot("2026-11-29T23:36:01", 1)))
        assertFalse(freshest.isStale(snapshot("2026-11-29T23:36:01", 1)))
        assertFalse(freshest.isStale(snapshot("2026-11-29T23:37:01", 0)))
    }

    @Test
    fun `sin hora no se descarta ni se guarda`() {
        val freshest = FreshestArrivals()
        assertFalse(freshest.isStale(snapshot(null, 3)))
        assertNull(freshest.newest(key))
    }

    @Test
    fun `cada parada va por separado`() {
        val freshest = FreshestArrivals()
        freshest.isStale(snapshot("2026-11-29T23:36:01", 1))
        assertFalse(freshest.isStale(snapshot("2026-11-29T23:35:01", 4, StopKey(TransportMode.TRAM, "203"))))
    }
}
