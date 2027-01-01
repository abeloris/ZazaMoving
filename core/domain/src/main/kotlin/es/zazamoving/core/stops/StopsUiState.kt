package es.zazamoving.core.stops

import es.zazamoving.core.DataError
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.search.StopSearch
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode

/**
 * Una parada lista para pintar. [riding]: las Bizi se colorean por anclajes,
 * no por bicis. [next]: próximos tranvías, si se leyeron hace poco.
 */
data class StopItem(
    val stop: Stop,
    val distanceMeters: Double?,
    val favourite: Boolean,
    val riding: Boolean = false,
    val next: StopArrivals? = null,
)

data class StopsUiState(
    val allStops: List<Stop> = emptyList(),
    val visibleModes: Set<TransportMode> = TransportMode.entries.toSet(),
    val favourites: Set<StopKey> = emptySet(),
    val location: Coordinates? = null,
    val query: String = "",
    val refreshing: Boolean = false,
    val lastError: DataError? = null,
    val lastRefreshMillis: Long? = null,
    /** Modos que fallaron en el último refresco (vacío si todo fue bien). */
    val failedModes: Set<TransportMode> = emptySet(),
    /** Algún modo sí se pudo actualizar (un fallo a medias, no un apagón). */
    val partialFailure: Boolean = false,
    /** "Llevo una Bizi": lo que importa son los anclajes libres. */
    val ridingBike: Boolean = false,
    /** Próximos tranvías de cada andén (vacío si la última lectura es vieja). */
    val tramTimes: Map<StopKey, StopArrivals> = emptyMap(),
) {
    /**
     * Resultado de búsqueda (o las más cercanas si no hay texto): las [limit]
     * primeras como filas, y cuántas hay en total (para saber si quedan más).
     * Se llama fuera del hilo principal.
     */
    fun listItems(limit: Int, from: Coordinates? = location): Pair<List<StopItem>, Int> {
        val all = StopSearch.search(allStops, query, visibleModes, from)
        val items = all.take(limit).map { StopItem(it.stop, it.distanceMeters, it.stop.key in favourites, ridingBike, tramTimes[it.stop.key]) }
        return items to all.size
    }

    fun favouriteItems(): List<StopItem> =
        StopSearch.search(allStops.filter { it.key in favourites }, "", TransportMode.entries.toSet(), location)
            .map { StopItem(it.stop, it.distanceMeters, true, ridingBike, tramTimes[it.stop.key]) }
}
