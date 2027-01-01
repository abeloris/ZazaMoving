package es.zazamoving.core.alerts

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day
    private val here = Coordinates(41.6520, -0.8800)

    private val tram = ServiceAlert("tram:1", AlertSource.TRAM, "Servicio interrumpido", "", listOf("L1"))
    private val busNew = ServiceAlert("bus:1", AlertSource.BUS, "Corte Coso", "", listOf("32", "35"), publishedAt = now - day)
    private val busOld = ServiceAlert("bus:2", AlertSource.BUS, "Desvío 22", "", listOf("22"), publishedAt = now - 20 * day)
    private val busGone = ServiceAlert("bus:3", AlertSource.BUS, "Huelga", "", listOf("32"), publishedAt = now - 40 * day)
    private val snapshot = AlertsSnapshot()
        .replace(AlertSource.BUS, listOf(busOld, busNew, busGone), now)
        .replace(AlertSource.TRAM, listOf(tram), now)

    private fun bus(id: String, vararg lines: String) =
        BusStop(StopKey(TransportMode.BUS, id), id.substringAfter('-'), "Poste", here, lines.toList())

    @Test
    fun `vigentes en orden y sin las pasadas`() {
        val active = Alerts.active(snapshot, now)
        assertEquals(listOf("tram:1", "bus:1", "bus:2"), active.map { it.id })
    }

    @Test
    fun `una parada ve los avisos de sus lineas`() {
        val active = Alerts.active(snapshot, now)
        assertEquals(listOf("bus:1"), Alerts.forStop(bus("tuzsa-1", "35", "38"), active, now).map { it.id })
        // Una alteración de hace 20 días ya no sale en la ficha (sí en la lista).
        assertEquals(emptyList<String>(), Alerts.forStop(bus("tuzsa-2", "22"), active, now).map { it.id })
        // Los postes rurales no tienen alteraciones de Avanza.
        assertEquals(emptyList<String>(), Alerts.forStop(bus("rural-1", "32"), active, now).map { it.id })
        val tramStop = TramStop(StopKey(TransportMode.TRAM, "101"), "Academia", here, listOf("L1"))
        assertEquals(listOf("tram:1"), Alerts.forStop(tramStop, active, now).map { it.id })
    }

    @Test
    fun `nuevos solo tranvia y bus recientes`() {
        val notify = Alerts.worthNotifying(Alerts.active(snapshot, now), now)
        assertEquals(listOf("tram:1", "bus:1"), notify.map { it.id })
    }

    @Test
    fun `se guarda y se lee igual`() {
        val decoded = AlertsSnapshot.decode(snapshot.encode())
        assertEquals(snapshot, decoded)
        assertTrue(AlertsSnapshot.decode("no es json").alerts.isEmpty())
        assertTrue(AlertsSnapshot.decode(null).alerts.isEmpty())
    }
}
