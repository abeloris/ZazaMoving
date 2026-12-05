package es.zazamoving.core.search

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TransportMode

/** Una parada con su distancia al usuario, si se conoce. */
data class RankedStop(val stop: Stop, val distanceMeters: Double?)

/**
 * Filtra y ordena paradas: por texto (nombre, número de poste/estación o
 * línea) y por cercanía.
 */
object StopSearch {

    /** Una parada con sus textos ya normalizados: quitar tildes es lo caro, se hace una vez. */
    private class Indexed(val stop: Stop, val name: String, val words: List<String>, val number: String?, val lines: List<String>)

    /**
     * Índice de la última lista vista. La lista sólo cambia con un refresco,
     * pero se busca en ella en cada letra y en cada posición GPS, y normalizar
     * 1 400 nombres cada vez es lento.
     */
    @Volatile
    private var cache: Pair<List<Stop>, List<Indexed>>? = null

    private fun index(stops: List<Stop>): List<Indexed> {
        cache?.let { (source, indexed) -> if (source === stops) return indexed }
        val indexed = stops.map { stop ->
            val name = TextNormalizer.normalize(stop.name)
            Indexed(
                stop = stop,
                name = name,
                words = name.split(' '),
                number = when (stop) {
                    is BusStop -> stop.number
                    is BiziStation -> stop.number
                    else -> null
                },
                lines = stop.lines.map { TextNormalizer.normalize(it) },
            )
        }
        cache = stops to indexed
        return indexed
    }

    fun search(
        stops: List<Stop>,
        query: String,
        modes: Set<TransportMode>,
        from: Coordinates?,
        limit: Int = Int.MAX_VALUE,
    ): List<RankedStop> {
        val terms = TextNormalizer.normalize(query).split(' ').filter { it.isNotEmpty() }
        if (terms.isEmpty()) {
            // Sin texto no hace falta el índice: sólo cercanía.
            return stops.asSequence()
                .filter { it.mode in modes }
                .map { RankedStop(it, from?.distanceTo(it.position)) }
                .sortedWith(compareBy<RankedStop> { it.distanceMeters ?: Double.MAX_VALUE }.thenBy { it.stop.name })
                .take(limit)
                .toList()
        }
        return index(stops).asSequence()
            .filter { it.stop.mode in modes }
            .mapNotNull { entry ->
                val score = score(entry, terms) ?: return@mapNotNull null
                Triple(entry.stop, score, from?.distanceTo(entry.stop.position))
            }
            .sortedWith(compareBy<Triple<Stop, Int, Double?>> { -it.second }.thenBy { it.third ?: Double.MAX_VALUE }.thenBy { it.first.name })
            .take(limit)
            .map { RankedStop(it.first, it.third) }
            .toList()
    }

    /**
     * `null` si algún término no casa. Más puntos cuanto más exacta la
     * coincidencia: número exacto > línea exacta > inicio de palabra > subcadena.
     */
    private fun score(entry: Indexed, terms: List<String>): Int? {
        var total = 0
        for (term in terms) {
            total += when {
                entry.number != null && term == entry.number -> 100
                term in entry.lines -> 60
                entry.words.any { it.startsWith(term) } -> 20
                entry.name.contains(term) -> 5
                entry.number != null && entry.number.startsWith(term) -> 3
                else -> return null
            }
        }
        return total
    }
}
