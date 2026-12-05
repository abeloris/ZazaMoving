package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Test

class JourneyStopsTest {
    private val bizi32 = BiziStation(StopKey(TransportMode.BIZI, "112"), "32", "Hospital Provincial", Coordinates(41.6440, -0.8900), 5, 10, true, null)
    private val tramNear = TramStop(StopKey(TransportMode.TRAM, "1312"), "Plaza Aragón", Coordinates(41.64795, -0.88516), listOf("L1"))
    private val tramFar = TramStop(StopKey(TransportMode.TRAM, "1302"), "Plaza España", Coordinates(41.6514, -0.8816), listOf("L1"))

    private fun leg(mode: LegMode, from: LegPlace, to: LegPlace) =
        Leg(mode, from, to, 0, 60_000, null, null, null, 0, false, emptyList())

    @Test
    fun `encuentra la Bizi por número y el tranvía por cercanía`() {
        val journey = Journey(
            listOf(
                leg(LegMode.WALK, LegPlace("", Coordinates(41.64, -0.89)), LegPlace("Hospital Provincial", bizi32.position, "32")),
                leg(LegMode.BIZI, LegPlace("Hospital Provincial", bizi32.position, "32"), LegPlace("Otra", Coordinates(41.60, -0.80), "999")),
                // El GTFS pone el andén a unos metros del poste del Ayuntamiento.
                leg(LegMode.TRAM, LegPlace("Plaza Aragón", Coordinates(41.647915, -0.885164)), LegPlace("Lejos", Coordinates(41.70, -0.95))),
            ),
        )
        assertEquals(setOf(bizi32.key, tramNear.key), JourneyStops.keysFor(journey, listOf(bizi32, tramNear, tramFar)))
    }
}
