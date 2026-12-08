package es.zazamoving.core.zaragoza

import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.ArrivalSource
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TramScheduleTest {
    private fun fixture(name: String) = javaClass.getResource("/transitous/$name")!!.readText()

    private fun parse(name: String) = (TramSchedule.parse(fixture(name)) as Outcome.Success).value

    @Test
    fun `los andenes se piden con cuatro cifras`() {
        assertEquals("es-Tranvía-de-Zaragoza_0101", TramSchedule.stopId("101"))
        assertEquals("es-Tranvía-de-Zaragoza_1301", TramSchedule.stopId("1301"))
        assertTrue(TramSchedule.url("101", 8).contains("stopId=es-Tranv%C3%ADa-de-Zaragoza_0101"))
    }

    @Test
    fun `separa los dos andenes de la respuesta con sus sentidos`() {
        val byPlatform = parse("stoptimes_1301.json")
        assertEquals(setOf("1301", "1302"), byPlatform.keys)
        assertTrue(byPlatform.getValue("1301").all { it.destination == "Mago de Oz" })
        assertTrue(byPlatform.getValue("1302").all { it.destination == "Avenida de la Academia" })
        assertEquals("L1", byPlatform.getValue("1301").first().line)
        // Plaza Aragón: 1311 y 1312, como en el Ayuntamiento.
        assertEquals(setOf("1311", "1312"), parse("stoptimes_1311.json").keys)
    }

    @Test
    fun `pasa los pasos a minutos y quita los que ya pasaron`() {
        val departures = parse("stoptimes_1301.json").getValue("1301") // 11:39, 11:49, 11:59 UTC
        val arrivals = TramSchedule.arrivals("1301", departures, Instant.parse("2026-12-08T11:40:30Z"))
        assertEquals(ArrivalSource.TRANSITOUS_SCHEDULE, arrivals.source)
        assertTrue(arrivals.source.isSchedule)
        assertEquals(
            listOf(ArrivalEstimate.InMinutes(9), ArrivalEstimate.InMinutes(19)),
            arrivals.arrivals.map { it.estimate },
        )
    }

    @Test
    fun `de noche no enseña pasos de dentro de horas`() {
        val departures = parse("stoptimes_1301.json").getValue("1301")
        val arrivals = TramSchedule.arrivals("1301", departures, Instant.parse("2026-12-08T08:00:00Z"))
        assertTrue(arrivals.arrivals.isEmpty())
    }
}
