package es.zazamoving.feature.journey

import android.content.Context
import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import es.zazamoving.core.DataError
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyFilter
import es.zazamoving.core.journey.JourneyRanking
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.biziByNumber
import es.zazamoving.core.ui.R
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.network.JourneyRemoteSource
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.data.stops.StopsBoard
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Por qué no hay lista que enseñar. */
enum class JourneyBlocker { NO_DESTINATION, NO_LOCATION, SAME_PLACE }

data class JourneyState(
    val from: PlacePoint? = null,
    val to: PlacePoint? = null,
    /** null = salir ahora. */
    val departureMillis: Long? = null,
    val filter: JourneyFilter = JourneyFilter.ALL,
    val loading: Boolean = false,
    val all: List<Journey>? = null,
    val error: DataError? = null,
    val blocker: JourneyBlocker? = null,
    val busNoticeDismissed: Boolean = false,
) {
    val shown: List<Journey> get() = all?.let { JourneyRanking.filter(it, filter) }.orEmpty()
}

/**
 * Planificador: origen y destino (de los argumentos [ARG_FROM] y [ARG_TO]; sin origen, "mi
 * ubicación"), hora y las opciones mezcladas por hora de llegada.
 */
@HiltViewModel
class JourneyViewModel @Inject constructor(
    savedState: SavedStateHandle,
    @ApplicationContext context: Context,
    private val source: JourneyRemoteSource,
    private val preferences: AppPreferences,
    board: StopsBoard,
) : ViewModel() {

    private val _state = MutableStateFlow(JourneyState())
    val state: StateFlow<JourneyState> = _state.asStateFlow()

    private var myLocation: Coordinates? = null
    private var job: Job? = null
    private var lastQuery: Triple<Coordinates, Coordinates, Long?>? = null

    /** Bicis y anclajes de ahora, por número de estación (para los tramos Bizi). */
    val bizi: StateFlow<Map<String, BiziStation>> = board.state
        .map { it.allStops }
        .distinctUntilChanged()
        .map { biziByNumber(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        init(
            from = savedState.get<Bundle>(ARG_FROM)?.let { PlacePoint.fromBundle(it) }
                ?: PlacePoint.myLocation(context.getString(R.string.search_my_location)),
            to = savedState.get<Bundle>(ARG_TO)?.let { PlacePoint.fromBundle(it) },
        )
        viewModelScope.launch { board.location.collect(::onLocation) }
        viewModelScope.launch { runCatching { source.warmUpRoutes() } }
        viewModelScope.launch {
            preferences.busNoticeDismissed.collect { dismissed -> _state.update { it.copy(busNoticeDismissed = dismissed) } }
        }
    }

    fun dismissBusNotice() {
        viewModelScope.launch { preferences.setBusNoticeDismissed() }
    }

    private fun init(from: PlacePoint?, to: PlacePoint?) {
        if (_state.value.from != null || _state.value.to != null) return
        _state.update { it.copy(from = from, to = to) }
        plan()
    }

    fun setFrom(point: PlacePoint) {
        _state.update { it.copy(from = point) }
        plan()
    }

    fun setTo(point: PlacePoint) {
        _state.update { it.copy(to = point) }
        plan()
    }

    fun swap() {
        _state.update { it.copy(from = it.to, to = it.from) }
        plan()
    }

    fun setDeparture(millis: Long?) {
        _state.update { it.copy(departureMillis = millis) }
        plan()
    }

    fun setFilter(filter: JourneyFilter) {
        _state.update { it.copy(filter = filter) }
    }

    /** La primera posición que llegue desbloquea una búsqueda que esperaba "mi ubicación". */
    private fun onLocation(position: Coordinates?) {
        val hadNone = myLocation == null
        myLocation = position
        if (hadNone && position != null && _state.value.blocker == JourneyBlocker.NO_LOCATION) plan()
    }

    fun retry() {
        lastQuery = null
        plan()
    }

    private fun resolve(point: PlacePoint?): Coordinates? = if (point?.isMyLocation == true) myLocation else point?.position

    private fun plan() {
        val current = _state.value
        val from = resolve(current.from)
        val to = resolve(current.to)
        val blocker = when {
            current.to == null -> JourneyBlocker.NO_DESTINATION
            from == null || to == null -> JourneyBlocker.NO_LOCATION
            from.distanceTo(to) < SAME_PLACE_METERS -> JourneyBlocker.SAME_PLACE
            else -> null
        }
        if (blocker != null || from == null || to == null) {
            job?.cancel()
            _state.update { it.copy(blocker = blocker, loading = false, all = null, error = null) }
            return
        }
        val query = Triple(from, to, current.departureMillis)
        if (query == lastQuery && current.all != null) return
        lastQuery = query
        job?.cancel()
        _state.update { it.copy(blocker = null, loading = true, error = null) }
        job = viewModelScope.launch {
            // Leídas en cada búsqueda: un cambio en ajustes vale para la siguiente sin reiniciar nada.
            val options = preferences.planOptions.first()
            var first = true
            source.plan(from, to, current.departureMillis, options).collect { update ->
                when {
                    update.error != null -> {
                        lastQuery = null
                        _state.update { it.copy(loading = false, all = null, error = update.error) }
                    }
                    update.finished -> _state.update { it.copy(loading = false, all = update.journeys, error = null) }
                    // Lo que ya ha llegado se enseña; la barra sigue mientras faltan fuentes.
                    update.journeys.isNotEmpty() -> _state.update { it.copy(all = update.journeys, error = null) }
                    first -> _state.update { it.copy(all = null) } // no dejar a la vista la búsqueda anterior
                }
                first = false
            }
        }
    }

    companion object {
        const val ARG_FROM = "from"
        const val ARG_TO = "to"
        private const val SAME_PLACE_METERS = 40.0
    }
}
