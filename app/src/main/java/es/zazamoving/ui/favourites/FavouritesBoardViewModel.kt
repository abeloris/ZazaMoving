package es.zazamoving.ui.favourites

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import es.zazamoving.appContainer
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Tiempos de los postes de bus favoritos para Favoritos. El tranvía llega con el
 * panel general (StopItem.next) y las Bizi con su estado.
 */
class FavouritesBoardViewModel(application: Application) : AndroidViewModel(application) {

    data class Live(val arrivals: StopArrivals? = null, val error: DataError? = null, val loading: Boolean = true)

    private val _live = MutableStateFlow<Map<StopKey, Live>>(emptyMap())
    val live: StateFlow<Map<StopKey, Live>> = _live.asStateFlow()

    suspend fun refresh(stops: List<BusStop>, force: Boolean = false) = coroutineScope {
        val repository = getApplication<Application>().appContainer.arrivalsRepository
        stops.map { stop ->
            async {
                _live.update { it + (stop.key to (it[stop.key]?.copy(loading = true) ?: Live())) }
                val result = repository.arrivals(stop, force)
                _live.update { map ->
                    val next = when (result) {
                        is Outcome.Success -> Live(result.value, null, loading = false)
                        // "Sin tiempos" deja sin valor los de antes; otro fallo los conserva junto al error.
                        is Outcome.Failure -> if (result.error is DataError.NoLiveTimes) {
                            Live(null, result.error, loading = false)
                        } else {
                            (map[stop.key] ?: Live()).copy(error = result.error, loading = false)
                        }
                    }
                    map + (stop.key to next)
                }
            }
        }.awaitAll()
    }
}
