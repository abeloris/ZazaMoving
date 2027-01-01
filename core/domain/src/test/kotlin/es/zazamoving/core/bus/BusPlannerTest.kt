package es.zazamoving.core.bus

import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import java.io.File
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BusPlannerTest {

    // Postes en línea recta de oeste a este, ~800 m entre cada uno.
    private val a = Coordinates(41.650, -0.900)
    private val b = Coordinates(41.650, -0.890)
    private val c = Coordinates(41.650, -0.880)
    private val d = Coordinates(41.650, -0.870)
    private val e = Coordinates(41.660, -0.870)
    private val f = Coordinates(41.670, -0.870)

    private fun stop(n: String, p: Coordinates, name: String) = "\"$n\":[${p.latitude},${p.longitude},\"$name\"]"

    private fun pattern(line: String, headsign: String, stops: List<String>, times: List<Int>, headway: Int) =
        """{"line":"$line","headsign":"$headsign","stops":${stops.map { "\"$it\"" }},"times":$times,
           "shape":"","cuts":[],"headway":{"wd":${List(28) { if (it in 6..22) headway else 0 }},"sa":[],"su":[]}}"""

    private val network = (
        BusNetwork.parse(
            """{"version":"test","stops":{${listOf(
                stop("1", a, "Uno"), stop("2", b, "Dos"), stop("3", c, "Tres"),
                stop("4", d, "Cuatro"), stop("5", e, "Cinco"), stop("6", f, "Seis"),
            ).joinToString(",")}},
            "patterns":[
              ${pattern("35", "Parque Goya", listOf("1", "2", "3", "4"), listOf(0, 120, 240, 360), 10)},
              ${pattern("35", "Seminario", listOf("4", "3", "2", "1"), listOf(0, 120, 240, 360), 10)},
              ${pattern("Ci1", "Circular", listOf("4", "5", "6"), listOf(0, 150, 300), 6)}
            ]}""",
        ) as Outcome.Success
        ).value

    private val planner = BusPlanner(network)

    private fun BusPlanner.Candidate.lines() = rides.map { it.pattern.line }

    /** Martes 1 de diciembre de 2026, 10:00 en Zaragoza. */
    private val now = ZonedDateTime.of(2026, 12, 1, 10, 0, 0, 0, BusPlanner.ZONE).toInstant().toEpochMilli()

    @Test
    fun `viaje directo con la hora del tiempo real`() {
        val candidates = planner.candidates(a, d)
        assertEquals(listOf("35"), candidates.first().lines())
        assertEquals(setOf("1"), planner.postesToAsk(candidates.take(1)))
        val live = mapOf("1" to listOf(Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(4))))
        val journey = planner.journeys(a, d, candidates.take(1), now, now, live).single()
        val bus = journey.legs.single { it.mode == LegMode.BUS }
        assertEquals(now + 4 * 60_000, bus.startMillis)
        assertEquals(now + 4 * 60_000 + 360_000, bus.endMillis)
        assertTrue(bus.realTime)
        assertFalse(bus.estimated)
        assertEquals("Uno", bus.from.name)
        assertEquals("Cuatro", bus.to.name)
        assertEquals(2, bus.intermediateStops)
    }

    @Test
    fun `sin tiempo real cuenta media frecuencia de espera`() {
        val candidates = planner.candidates(a, d).take(1)
        val bus = planner.journeys(a, d, candidates, now, now, emptyMap()).single().legs.single { it.mode == LegMode.BUS }
        assertEquals(now + 5 * 60_000, bus.startMillis)
        assertTrue(bus.estimated)
        assertFalse(bus.realTime)
    }

    @Test
    fun `de noche sin servicio no hay viaje`() {
        val night = ZonedDateTime.of(2026, 12, 1, 3, 0, 0, 0, BusPlanner.ZONE).toInstant().toEpochMilli()
        val candidates = planner.candidates(a, d).take(1)
        assertTrue(planner.journeys(a, d, candidates, night, night, emptyMap()).isEmpty())
    }

    @Test
    fun `coge el bus del sentido correcto`() {
        val candidates = planner.candidates(a, d).take(1)
        val live = mapOf(
            "1" to listOf(
                Arrival("35", "Seminario", ArrivalEstimate.InMinutes(1)),
                Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(7)),
            ),
        )
        val bus = planner.journeys(a, d, candidates, now, now, live).single().legs.single { it.mode == LegMode.BUS }
        assertEquals(now + 7 * 60_000, bus.startMillis)
    }

    @Test
    fun `si no llegas al bus anunciado espera al siguiente`() {
        // Andar a 650 m del poste lleva unos 11 min: el bus de dentro de 2 min no sirve.
        val origin = Coordinates(41.650, -0.9078)
        val candidates = planner.candidates(origin, d).take(1)
        val live = mapOf("1" to listOf(Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(2)), Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(20))))
        val bus = planner.journeys(origin, d, candidates, now, now, live).single().legs.single { it.mode == LegMode.BUS }
        assertEquals(now + 20 * 60_000, bus.startMillis)
        assertTrue(bus.realTime)
    }

    @Test
    fun `con transbordo cuando no hay directo`() {
        val candidates = planner.candidates(a, f)
        val transfer = candidates.first { it.rides.size == 2 }
        assertEquals(listOf("35", "Ci1"), transfer.lines())
        val legs = planner.journeys(a, f, listOf(transfer), now, now, emptyMap()).single().legs
        val buses = legs.filter { it.mode == LegMode.BUS }
        assertEquals(2, buses.size)
        assertTrue(buses[1].startMillis >= buses[0].endMillis + 60_000)
    }

    @Test
    fun `si se llega antes andando no propone bus`() {
        assertTrue(planner.candidates(a, Coordinates(41.6505, -0.8990)).isEmpty())
    }

    @Test
    fun `la red real de la app se lee y encuentra rutas por Zaragoza`() {
        val file = File("../../app/src/main/assets/bus/network.json")
        val real = (BusNetwork.parse(file.readText()) as Outcome.Success).value
        assertTrue(real.patterns.size > 100)
        assertTrue(real.patterns.any { it.line == "Ci1" })
        val realPlanner = BusPlanner(real)
        // Plaza de España -> Campus Río Ebro (Actur).
        val candidates = realPlanner.candidates(Coordinates(41.6519, -0.8807), Coordinates(41.6830, -0.8890))
        assertTrue(candidates.isNotEmpty())
        candidates.forEach { c -> c.rides.forEach { r -> assertTrue(r.board < r.alight && r.rideSeconds > 0) } }
        val journeys = realPlanner.journeys(Coordinates(41.6519, -0.8807), Coordinates(41.6830, -0.8890), candidates, now, now, emptyMap())
        assertTrue(journeys.isNotEmpty())
        journeys.forEach { j -> j.legs.filter { it.mode == LegMode.BUS }.forEach { assertTrue(it.shape.size >= 2) } }
        println(journeys.joinToString("\n") { j -> j.legs.joinToString(" > ") { "${it.mode} ${it.line ?: ""} ${it.from.name}->${it.to.name} ${it.durationMillis / 60_000}min" } + "  total ${j.durationMillis / 60_000}min" })
    }
}
