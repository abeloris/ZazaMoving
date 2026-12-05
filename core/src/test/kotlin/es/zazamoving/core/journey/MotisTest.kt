package es.zazamoving.core.journey

import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.Polyline
import es.zazamoving.core.geocode.Photon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotisTest {
    private fun fixture(name: String) = javaClass.getResource("/motis/$name")!!.readText()

    private fun journeys(): List<Journey> = (Motis.parsePlan(fixture("plan_bizi.json")) as Outcome.Success).value

    @Test
    fun `lee el viaje en Bizi con sus estaciones`() {
        val bizi = journeys().first { it.usesBizi }
        assertEquals(listOf(LegMode.WALK, LegMode.BIZI, LegMode.WALK), bizi.legs.map { it.mode })
        val ride = bizi.legs[1]
        assertEquals("32", ride.from.biziNumber)
        assertEquals("Hospital Provincial", ride.from.name)
        assertEquals("133", ride.to.biziNumber)
        assertEquals(18 * 60_000L, ride.durationMillis)
        assertTrue(ride.shape.size > 2)
    }

    @Test
    fun `lee el tranvía como L1 con su destino`() {
        val tram = journeys().flatMap { it.legs }.first { it.mode == LegMode.TRAM }
        assertEquals("L1", tram.line)
        assertEquals("Avenida de la Academia", tram.headsign)
        assertEquals("Plaza Aragón", tram.from.name)
    }

    @Test
    fun `une sin duplicados y ordena por llegada`() {
        val all = journeys()
        val merged = JourneyRanking.merge(all, all)
        assertEquals(all.size, merged.size)
        assertEquals(merged.sortedBy { it.endMillis }, merged)
        assertTrue(JourneyRanking.filter(merged, JourneyFilter.TRAM).all { it.uses(LegMode.TRAM) })
        assertTrue(JourneyRanking.filter(merged, JourneyFilter.BIZI).all { it.usesBizi })
        assertTrue(JourneyRanking.filter(merged, JourneyFilter.BUS).none { j -> j.legs.none { it.mode == LegMode.BUS } })
    }

    @Test
    fun `el ritmo y la accesibilidad van en la petición sólo si se piden`() {
        val from = Coordinates(41.6, -0.9)
        val to = Coordinates(41.7, -0.8)
        val plain = Motis.planUrl(from, to, null, Motis.Query.TRANSIT)
        assertTrue(!plain.contains("pedestrianSpeed") && !plain.contains("pedestrianProfile"))
        val custom = Motis.planUrl(from, to, null, Motis.Query.TRANSIT, PlanOptions(WalkingPace.SLOW, accessible = true))
        assertTrue(custom.contains("pedestrianSpeed=0.9"))
        assertTrue(custom.contains("pedestrianProfile=WHEELCHAIR"))
    }

    @Test
    fun `descarta los viajes en autocares de ALSA o regionales y deja el bus urbano`() {
        fun leg(mode: String, stopId: String, agency: String, line: String) = """
            {"mode":"$mode","routeShortName":"$line","agencyName":"$agency",
             "startTime":"2026-11-30T08:00:00Z","endTime":"2026-11-30T08:20:00Z",
             "from":{"name":"A","stopId":"$stopId","lat":41.65,"lon":-0.88},
             "to":{"name":"B","stopId":"$stopId","lat":41.66,"lon":-0.87}}"""
        val body = """{"itineraries":[
            {"legs":[${leg("BUS", "es-ALSA-autobuses_0003625800000001", "ALSA", "ALSA - Zgz-P.Val")}]},
            {"legs":[${leg("BUS", "es-Autobuses-del-Gobierno-de-Aragón_61b9", "T06 - Áreas del Bajo Aragón con Zaragoza", "T06-01")}]},
            {"legs":[${leg("COACH", "es-Otro_1", "Otra", "X")}]},
            {"legs":[${leg("BUS", "es-Transporte-urbano-de-Zaragoza_17390", "Avanza Zaragoza S.A.U.", "35")}]},
            {"legs":[${leg("TRAM", "es-Tranvía-de-Zaragoza_1302", "Tranvías Urbanos de Zaragoza S.L.", "TRA")}]}
        ]}"""
        val lines = (Motis.parsePlan(body) as Outcome.Success).value.map { it.legs.single().line }
        assertEquals(listOf("35", "L1"), lines)
    }

    @Test
    fun `la consulta de tranvía sólo pide tranvía`() {
        val url = Motis.planUrl(Coordinates(41.6, -0.9), Coordinates(41.7, -0.8), null, Motis.Query.TRAM)
        assertTrue(url.contains("transitModes=TRAM"))
    }

    @Test
    fun `respuesta ilegible es un fallo, no una excepción`() {
        assertTrue(Motis.parsePlan("<html>") is Outcome.Failure)
    }

    @Test
    fun `decodifica polilíneas de Google`() {
        // Ejemplo de la documentación de Google (precisión 5).
        val points = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(listOf(Coordinates(38.5, -120.2), Coordinates(40.7, -120.95), Coordinates(43.252, -126.453)), points)
    }

    @Test
    fun `Photon da nombre, calle y barrio`() {
        val results = (Photon.parse(fixture("photon.json")) as Outcome.Success).value
        val first = results.first()
        assertEquals("Mercadona", first.name)
        assertTrue(first.detail, first.detail.contains("Delicias"))
    }
}
