package es.zazamoving.core.journey

import es.zazamoving.core.streets.StreetRoute

import es.zazamoving.core.geo.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeLanesTest {
    private fun p(east: Int) = Coordinates(41.65, -0.90 + east * 0.001)
    private fun leg(mode: LegMode, from: Int, to: Int, start: Long, end: Long) = Leg(
        mode, LegPlace("x$from", p(from)), LegPlace("x$to", p(to)), start, end,
        distanceMeters = p(from).distanceTo(p(to)), line = null, headsign = null, intermediateStops = 0,
        realTime = false, shape = listOf(p(from), p(to)),
    )

    private fun route(meters: Double, seconds: Double) = StreetRoute(listOf(p(2), p(5), p(10)), meters, seconds)

    @Test
    fun `cambia el trazado y corre lo que va detras`() {
        val journey = Journey(listOf(leg(LegMode.BIZI, 2, 10, 0, 120_000), leg(LegMode.WALK, 10, 11, 120_000, 180_000)))
        val original = journey.legs[0].distanceMeters!!
        val result = BikeLanes.apply(journey, 0, route(original * 1.1, 180.0))!!
        assertEquals(180_000, result.legs[0].endMillis)
        assertEquals(180_000, result.legs[1].startMillis)
        assertEquals(240_000, result.legs[1].endMillis)
        assertEquals(p(2), result.legs[0].shape.first())
        assertEquals(p(10), result.legs[0].shape.last())
    }

    @Test
    fun `no acepta un rodeo demasiado largo`() {
        val journey = Journey(listOf(leg(LegMode.BIZI, 2, 10, 0, 120_000)))
        assertNull(BikeLanes.apply(journey, 0, route(journey.legs[0].distanceMeters!! * 1.6, 130.0)))
    }

    @Test
    fun `no hace perder el bus siguiente`() {
        val journey = Journey(
            listOf(
                leg(LegMode.BIZI, 2, 10, 0, 120_000),
                leg(LegMode.WALK, 10, 11, 120_000, 150_000),
                leg(LegMode.BUS, 11, 20, 240_000, 600_000),
            ),
        )
        val meters = journey.legs[0].distanceMeters!!
        // 40 s más: llega con 50 s de margen, menos del minuto que se pide.
        assertNull(BikeLanes.apply(journey, 0, route(meters, 160.0)))
        // 20 s más: margen de 70 s, vale; el bus no cambia de hora.
        val ok = BikeLanes.apply(journey, 0, route(meters, 140.0))!!
        assertEquals(240_000, ok.legs[2].startMillis)
    }

}
