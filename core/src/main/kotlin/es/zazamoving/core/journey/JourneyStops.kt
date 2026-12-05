package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.transport.biziByNumber

/**
 * Las paradas de la app que usa un viaje: dónde se coge y se deja la Bizi, y
 * dónde se sube y se baja del tranvía o del bus. El mapa las enseña aunque su
 * modo esté oculto, para poder tocarlas y ver sus tiempos.
 *
 * Las rutas vienen de otra fuente (Transitous), con sus propios ids:
 * - Bizi: por el número de estación, que es el mismo en las dos ("32-Hospital Provincial");
 * - tranvía y bus: la parada de ese modo más cercana al punto de subida o bajada,
 *   si está a menos de [MAX_DISTANCE_METERS] (las dos fuentes no colocan el
 *   poste exactamente en el mismo sitio).
 */
object JourneyStops {
    const val MAX_DISTANCE_METERS = 80.0

    fun keysFor(journey: Journey, stops: List<Stop>): Set<StopKey> {
        val bizi = biziByNumber(stops)
        return journey.legs.flatMap { leg ->
            val mode = when (leg.mode) {
                LegMode.BIZI -> TransportMode.BIZI
                LegMode.TRAM -> TransportMode.TRAM
                LegMode.BUS -> TransportMode.BUS
                else -> return@flatMap emptyList()
            }
            listOf(leg.from, leg.to).mapNotNull { place ->
                place.biziNumber?.let { bizi[it]?.key } ?: nearest(stops, mode, place.position)
            }
        }.toSet()
    }

    /** La parada de la app donde se sube en un tramo de bus o tranvía (null si no se reconoce). */
    fun boardingStop(leg: Leg, stops: List<Stop>): StopKey? {
        val mode = when (leg.mode) {
            LegMode.TRAM -> TransportMode.TRAM
            LegMode.BUS -> TransportMode.BUS
            else -> return null
        }
        return nearest(stops, mode, leg.from.position)
    }

    private fun nearest(stops: List<Stop>, mode: TransportMode, position: Coordinates): StopKey? =
        stops.asSequence()
            .filter { it.mode == mode }
            .map { it to it.position.distanceTo(position) }
            .filter { it.second <= MAX_DISTANCE_METERS }
            .minByOrNull { it.second }
            ?.first?.key
}
