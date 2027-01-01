package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.streets.StreetRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalkShapesTest {
    private val a = Coordinates(41.650, -0.880)
    private val b = Coordinates(41.652, -0.878)
    private val c = Coordinates(41.660, -0.870)

    private fun leg(mode: LegMode, from: Coordinates, to: Coordinates, shape: List<Coordinates> = listOf(from, to)) = Leg(
        mode = mode, from = LegPlace("", from), to = LegPlace("Parada", to), startMillis = 0, endMillis = 60_000,
        distanceMeters = from.distanceTo(to), line = if (mode == LegMode.BUS) "35" else null, headsign = null,
        intermediateStops = 0, realTime = false, shape = shape,
    )

    @Test
    fun `solo los tramos a pie sin trazado`() {
        val journey = Journey(listOf(leg(LegMode.WALK, a, b), leg(LegMode.BUS, b, c), leg(LegMode.WALK, c, c)))
        assertEquals(listOf(0), WalkShapes.legsToShape(journey))
    }

    @Test
    fun `pone el trazado por la calle y deja las horas`() {
        val journey = Journey(listOf(leg(LegMode.WALK, a, b), leg(LegMode.BUS, b, c)))
        val corner = Coordinates(41.652, -0.880)
        val shaped = WalkShapes.apply(journey, 0, StreetRoute(listOf(a, corner, b), 390.0, 300.0))!!
        assertEquals(listOf(a, a, corner, b, b), shaped.legs[0].shape)
        assertEquals(390.0, shaped.legs[0].distanceMeters!!, 0.1)
        assertEquals(journey.legs[0].endMillis, shaped.legs[0].endMillis)
    }

    @Test
    fun `una ruta absurda se descarta`() {
        val journey = Journey(listOf(leg(LegMode.WALK, a, b)))
        assertNull(WalkShapes.apply(journey, 0, StreetRoute(listOf(a, b), 5_000.0, 3_000.0)))
    }
}
