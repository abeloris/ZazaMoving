package es.zazamoving.feature.alerts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.DataError
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.Alerts
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.ui.alerts.AlertCard
import es.zazamoving.data.AlertsRepository
import es.zazamoving.data.AlertsState
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.StopRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/** Qué enseña una sección cuando no tiene avisos que listar. */
enum class SectionContent { ALERTS, NONE, LOADING, NEVER_LOADED }

@Immutable
data class AlertsSection(
    val source: AlertSource,
    val cards: List<AlertCard>,
    val content: SectionContent,
    val fetchedAt: Long? = null,
    val error: DataError? = null,
)

@Immutable
data class AlertsUiState(
    val sections: List<AlertsSection> = emptyList(),
    val nowMillis: Long = 0,
    /** La rueda solo sale si se ha pedido refrescar a mano (el RSS de Avanza tarda). */
    val refreshing: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlertsViewModel @Inject constructor(
    private val repository: AlertsRepository,
    stops: StopRepository,
    preferences: AppPreferences,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    /** Las pestañas ocultas siguen "empezadas": sin esto, la lista se recalcularía sin verse. */
    private val visible = MutableStateFlow(true)
    private val pulled = MutableStateFlow(false)

    /** Las líneas de tus paradas favoritas; la posición y las Bizi no deben repintar la lista. */
    private val favouriteLines: Flow<Set<String>> = combine(stops.stops, preferences.favourites) { all, favourites ->
        val mine = all.filter { it.key in favourites }
        mine.filterIsInstance<BusStop>().flatMapTo(mutableSetOf()) { it.lines } +
            (if (mine.any { it is TramStop }) setOf("L1") else emptySet())
    }.distinctUntilChanged()

    /** Un tic por minuto, para que la vigencia de los avisos siga al día con la pantalla abierta. */
    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }

    val state: StateFlow<AlertsUiState> = visible
        .flatMapLatest { shown ->
            if (!shown) {
                emptyFlow()
            } else {
                combine(repository.state, favouriteLines, clock, pulled) { alerts, lines, now, pulled ->
                    AlertsUiState(sections(alerts, lines, now), now, pulled && alerts.refreshing.isNotEmpty())
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertsUiState())

    /** El aviso abierto en la ficha; se cierra solo si deja de estar vigente. */
    val selected: StateFlow<ServiceAlert?> = combine(repository.state, savedState.getStateFlow<String?>(SELECTED, null)) { alerts, id ->
        val alert = id?.let { wanted -> alerts.snapshot.alerts.firstOrNull { it.id == wanted } }
        if (id != null && alert == null && alerts.loaded) savedState[SELECTED] = null
        alert
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        repository.state.onEach { if (it.refreshing.isEmpty()) pulled.value = false }.launchIn(viewModelScope)
    }

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    fun refresh() {
        pulled.value = true
        repository.refreshInBackground(force = true)
    }

    fun open(alertId: String) {
        savedState[SELECTED] = alertId
    }

    fun close() {
        savedState[SELECTED] = null
    }

    private fun sections(alerts: AlertsState, favouriteLines: Set<String>, now: Long): List<AlertsSection> {
        val active = Alerts.active(alerts.snapshot, now)

        fun section(source: AlertSource, cards: List<AlertCard>) = AlertsSection(
            source = source,
            cards = cards,
            content = when {
                cards.isNotEmpty() -> SectionContent.ALERTS
                alerts.snapshot.fetchedAt[source] != null -> SectionContent.NONE
                source in alerts.refreshing || !alerts.loaded -> SectionContent.LOADING
                else -> SectionContent.NEVER_LOADED
            },
            fetchedAt = alerts.snapshot.fetchedAt[source],
            error = alerts.errors[source],
        )

        val tram = active.filter { it.source == AlertSource.TRAM }.map { AlertCard.of(it, favouriteLines) }
        // Estable: las de tus líneas primero y, dentro, por fecha.
        val bus = active.filter { it.source == AlertSource.BUS }
            .map { AlertCard.of(it, favouriteLines) }
            .sortedByDescending { it.yours }
        return listOf(section(AlertSource.TRAM, tram), section(AlertSource.BUS, bus))
    }

    private companion object {
        const val SELECTED = "alert"
    }
}
