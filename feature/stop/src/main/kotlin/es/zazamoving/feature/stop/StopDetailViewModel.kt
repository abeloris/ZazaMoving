package es.zazamoving.feature.stop

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.alerts.Alerts
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.data.AlertsRepository
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.StopRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StopDetailState(
    val stop: Stop? = null,
    val favourite: Boolean = false,
    val arrivals: StopArrivals? = null,
    val loadingArrivals: Boolean = false,
    val arrivalsError: DataError? = null,
    val arrivalsFetchedAt: Long? = null,
    /** Avisos que tocan a esta parada (sus líneas de bus o el tranvía). */
    val alerts: List<ServiceAlert> = emptyList(),
)

/** La ficha de una parada; la clave llega en los argumentos ([ARG_KEY]). */
@HiltViewModel
class StopDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val stops: StopRepository,
    private val preferences: AppPreferences,
    private val arrivalsRepository: ArrivalsRepository,
    private val alertsRepository: AlertsRepository,
) : ViewModel() {

    val key: StopKey = requireNotNull(StopKey.decode(savedState.get<String>(ARG_KEY).orEmpty())) { "clave de parada inválida" }

    private data class ArrivalsState(
        val arrivals: StopArrivals? = null,
        val loading: Boolean = false,
        val error: DataError? = null,
        val fetchedAt: Long? = null,
    )

    private val arrivals = MutableStateFlow(ArrivalsState())
    private var loadJob: Job? = null

    val state: StateFlow<StopDetailState> = combine(
        stops.stop(key),
        preferences.favourites.map { key in it },
        arrivals,
        alertsRepository.state,
    ) { stop, favourite, live, alerts ->
        val now = System.currentTimeMillis()
        StopDetailState(
            stop = stop,
            favourite = favourite,
            arrivals = live.arrivals,
            loadingArrivals = live.loading,
            arrivalsError = live.error,
            arrivalsFetchedAt = live.fetchedAt,
            alerts = stop?.let { Alerts.forStop(it, Alerts.active(alerts.snapshot, now), now) }.orEmpty(),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StopDetailState())

    /**
     * Pide los tiempos de llegada (bus/tranvía) o refresca la estación (Bizi).
     * Con [force] (tocar la hora) no vale lo leído hace unos segundos por otra pantalla.
     */
    fun refresh(force: Boolean = false) {
        if (loadJob?.isActive == true) return
        // Los avisos del tranvía cambian en minutos: con la ficha abierta, se miran también.
        alertsRepository.refreshInBackground()
        loadJob = viewModelScope.launch {
            val stop = stops.stop(key).filterNotNull().first()
            if (stop is BiziStation) {
                arrivals.value = ArrivalsState(loading = true)
                val result = stops.refresh(setOf(stop.mode), force = true)
                arrivals.value = ArrivalsState(error = (result as? Outcome.Failure)?.error, fetchedAt = System.currentTimeMillis())
                return@launch
            }
            arrivals.value = arrivals.value.copy(loading = true)
            arrivals.value = when (val result = arrivalsRepository.arrivals(stop, force)) {
                is Outcome.Success -> ArrivalsState(arrivals = result.value, fetchedAt = System.currentTimeMillis())
                // Si la fuente dice que no hay tiempos, los de antes ya no valen.
                is Outcome.Failure -> if (result.error is DataError.NoLiveTimes) {
                    ArrivalsState(error = result.error, fetchedAt = System.currentTimeMillis())
                } else {
                    // Si falla, se conservan los últimos tiempos junto al error.
                    arrivals.value.copy(loading = false, error = result.error)
                }
            }
        }
    }

    fun toggleFavourite() {
        viewModelScope.launch { preferences.toggleFavourite(key) }
    }

    companion object {
        const val ARG_KEY = "stop_key"
    }
}
