package es.zazamoving.core.testing

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode

/** Paradas de ejemplo para las capturas: una de cada modo, con datos reales de Zaragoza. */
object SampleStops {
    private val centre = Coordinates(41.6488, -0.8891)

    val bus = BusStop(StopKey(TransportMode.BUS, "719"), "719", "Pº Independencia N.º 24", centre, listOf("21", "32", "35", "38"))
    val tram = TramStop(StopKey(TransportMode.TRAM, "1301"), "Plaza de España", centre, listOf("L1"))
    val bizi = BiziStation(StopKey(TransportMode.BIZI, "12"), "12", "Plaza de Aragón", centre, 7, 9, true, null)
    val biziLow = BiziStation(StopKey(TransportMode.BIZI, "40"), "40", "Paseo Pamplona", centre, 1, 15, true, null)

    val items = listOf(
        StopItem(bizi, 80.0, favourite = true),
        StopItem(bus, 120.0, favourite = false),
        StopItem(tram, 190.0, favourite = false),
        StopItem(biziLow, 340.0, favourite = false),
    )
}
