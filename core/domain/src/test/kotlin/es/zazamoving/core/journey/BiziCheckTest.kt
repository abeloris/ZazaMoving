package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BiziCheckTest {
    // Una calle recta hacia el este: ~84 m por cada 0.001º de longitud.
    private fun p(east: Int) = Coordinates(41.65, -0.90 + east * 0.001)

    private fun leg(mode: LegMode, from: Int, to: Int, start: Long, end: Long, fromBizi: String? = null, toBizi: String? = null) = Leg(
        mode = mode, from = LegPlace("x$from", p(from), fromBizi), to = LegPlace("x$to", p(to), toBizi),
        startMillis = start, endMillis = end, distanceMeters = null, line = null, headsign = null,
        intermediateStops = 0, realTime = false, shape = listOf(p(from), p(to)),
    )

    private fun station(id: String, east: Int, bikes: Int, docks: Int = 10, inService: Boolean = true) =
        BiziStation(StopKey(TransportMode.BIZI, id), id, "E$id", p(east), bikes, docks, inService, null)

    private val now = 0L

    // Andar 0→4 hasta la estación 4, bici 4→20, andar 20→21.
    private val trip = Journey(
        listOf(
            leg(LegMode.WALK, 0, 4, 0, 300_000, toBizi = "4"),
            leg(LegMode.BIZI, 4, 20, 300_000, 900_000, fromBizi = "4", toBizi = "20"),
            leg(LegMode.WALK, 20, 21, 900_000, 960_000),
        ),
    )

    private fun check(journey: Journey, vararg stations: BiziStation) = BiziCheck.check(journey, stations.toList(), 1.3, now)

    @Test
    fun `con bicis y sitio no cambia nada`() {
        val checked = check(trip, station("4", 4, 8), station("20", 20, 2, docks = 8))!!
        assertSame(trip, checked.journey)
        assertTrue(checked.changedBikeLegs.isEmpty())
    }

    @Test
    fun `sin bicis sale de otra cercana`() {
        val checked = check(trip, station("4", 4, 0), station("6", 6, 5), station("20", 20, 2))!!
        val legs = checked.journey.legs
        assertEquals("6", legs[0].to.biziNumber)
        assertEquals("6", legs[1].from.biziNumber)
        assertEquals(legs[0].endMillis, legs[1].startMillis)
        assertEquals(legs[1].endMillis, legs[2].startMillis)
        assertEquals(setOf(1), checked.changedBikeLegs)
    }

    @Test
    fun `sin bicis y sin otra cerca, el viaje no vale`() {
        assertNull(check(trip, station("4", 4, 0), station("15", 15, 9), station("20", 20, 2)))
        assertNull(check(trip, station("4", 4, 7, inService = false), station("20", 20, 2)))
    }

    @Test
    fun `con una sola bici y nada mejor, se deja`() {
        assertSame(trip, check(trip, station("4", 4, 1), station("20", 20, 2))!!.journey)
    }

    @Test
    fun `saliendo de la misma estacion, se anade el tramo a pie hasta la otra`() {
        val direct = Journey(listOf(leg(LegMode.BIZI, 4, 20, 0, 600_000, fromBizi = "4", toBizi = "20")))
        val legs = check(direct, station("4", 4, 0), station("5", 5, 4), station("20", 20, 2))!!.journey.legs
        assertEquals(listOf(LegMode.WALK, LegMode.BIZI), legs.map { it.mode })
        assertEquals(null, legs[0].from.biziNumber)
        assertEquals("5", legs[1].from.biziNumber)
    }

    @Test
    fun `sin sitio al llegar deja la bici en otra y anda desde alli`() {
        val checked = check(trip, station("4", 4, 8), station("20", 20, 3, docks = 0), station("22", 22, 0, docks = 6))!!
        val legs = checked.journey.legs
        assertEquals("22", legs[1].to.biziNumber)
        assertEquals("22", legs[2].from.name.removePrefix("E"))
        assertEquals(p(21), legs[2].to.position)
        assertEquals(setOf(1), checked.changedBikeLegs)
    }

    @Test
    fun `mas adelante de media hora no se mira`() {
        val later = Journey(trip.legs.map { it.copy(startMillis = it.startMillis + 3_600_000, endMillis = it.endMillis + 3_600_000) })
        assertSame(later, check(later, station("4", 4, 0), station("20", 20, 2))!!.journey)
    }

    @Test
    fun `si ya no se llega al tranvia, el viaje no vale`() {
        val withTram = Journey(
            listOf(
                leg(LegMode.WALK, 0, 4, 0, 60_000, toBizi = "4"),
                leg(LegMode.BIZI, 4, 20, 60_000, 400_000, fromBizi = "4", toBizi = "20"),
                leg(LegMode.WALK, 20, 20, 400_000, 420_000),
                leg(LegMode.TRAM, 20, 30, 480_000, 900_000),
            ),
        )
        // La otra estación está lejos hacia atrás: se tarda mucho más en llegar al tranvía.
        assertNull(check(withTram, station("4", 4, 0), station("0", 0, 5), station("20", 20, 2)))
    }
}
