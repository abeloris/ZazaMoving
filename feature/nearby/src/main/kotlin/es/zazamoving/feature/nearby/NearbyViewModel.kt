package es.zazamoving.feature.nearby

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.DataError
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.data.stops.StopsBoard
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/** Qué dice la cabecera de la lista. */
enum class NearbyHeader { NEARBY, NO_LOCATION, RESULTS }

/** Por qué la lista está vacía. */
sealed interface NearbyEmpty {
    data class Failed(val error: DataError) : NearbyEmpty
    data object NoResults : NearbyEmpty
    data object NoStops : NearbyEmpty
}

@Immutable
data class NearbyUiState(
    /** Hasta que llegan las paradas no se enseña nada (ni "aún no hay paradas"). */
    val ready: Boolean = false,
    val items: List<StopItem> = emptyList(),
    val total: Int = 0,
    val header: NearbyHeader = NearbyHeader.NEARBY,
    val empty: NearbyEmpty? = null,
    val visibleModes: Set<TransportMode> = TransportMode.entries.toSet(),
    /** La rueda solo con un tirón: el refresco automático de cada minuto no la enseña. */
    val refreshing: Boolean = false,
) {
    val hasMore: Boolean get() = items.size < total
}

/**
 * "Cerca": búsqueda por nombre, número o línea; sin texto, las más cercanas. Pagina de
 * [PAGE] en [PAGE] y solo reordena si te has movido de verdad.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NearbyViewModel @Inject constructor(
    private val board: StopsBoard,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    val query: StateFlow<String> = savedState.getStateFlow(QUERY, "")

    /** Cuántas filas se piden ahora; vuelve a [PAGE] al cambiar la búsqueda o los modos. */
    private val limit = MutableStateFlow(PAGE)
    private val visible = MutableStateFlow(true)
    private val pulled = MutableStateFlow(false)

    // La posición, aparte y asentada; el resto del estado, sin ella (si no, cada lectura
    // del GPS volvería a preparar la lista aunque no te muevas).
    private val settled = board.state.map { it.location }.settled(RESORT_METERS)
    private val rest = board.state.map { it.copy(location = null) }.distinctUntilChanged()

    val state: StateFlow<NearbyUiState> = visible
        .flatMapLatest { shown ->
            if (!shown) {
                emptyFlow()
            } else {
                combine(rest, settled, query, limit, pulled) { stops, from, text, size, pulled ->
                    val board = stops.copy(location = from, query = text)
                    val (items, total) = board.listItems(size, from)
                    val error = board.lastError
                    NearbyUiState(
                        ready = true,
                        items = items,
                        total = total,
                        header = when {
                            text.isNotBlank() -> NearbyHeader.RESULTS
                            from != null -> NearbyHeader.NEARBY
                            else -> NearbyHeader.NO_LOCATION
                        },
                        empty = when {
                            items.isNotEmpty() || board.refreshing -> null
                            board.allStops.isEmpty() && error != null -> NearbyEmpty.Failed(error)
                            text.isNotBlank() -> NearbyEmpty.NoResults
                            else -> NearbyEmpty.NoStops
                        },
                        visibleModes = board.visibleModes,
                        refreshing = pulled && board.refreshing,
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NearbyUiState())

    init {
        board.state.onEach { if (!it.refreshing) pulled.value = false }.launchIn(viewModelScope)
        // Nueva búsqueda o modos distintos: otra vez con la primera tanda.
        combine(query, board.state.map { it.visibleModes }, ::Pair).distinctUntilChanged().drop(1)
            .onEach { limit.value = PAGE }
            .launchIn(viewModelScope)
    }

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    fun setQuery(text: String) {
        savedState[QUERY] = text
    }

    /** Cerca del final, la siguiente tanda (antes de llegar, para no ver el corte). */
    fun loadMore() {
        if (state.value.hasMore && limit.value <= state.value.items.size) limit.value += PAGE
    }

    fun refresh() {
        pulled.value = true
        board.refresh(force = true)
    }

    fun setModeVisible(mode: TransportMode, visible: Boolean) = board.setModeVisible(mode, visible)

    fun toggleFavourite(key: StopKey) = board.toggleFavourite(key)

    /** Solo deja pasar una posición nueva si está a más de [meters] de la última que dejó pasar. */
    private fun Flow<Coordinates?>.settled(meters: Double): Flow<Coordinates?> = flow {
        var last: Coordinates? = null
        var first = true
        collect { position ->
            val previous = last
            val moved = when {
                position == null || previous == null -> position != previous
                else -> previous.distanceTo(position) > meters
            }
            if (first || moved) {
                first = false
                last = position
                emit(position)
            }
        }
    }.distinctUntilChanged()

    companion object {
        /** Filas por tanda: llenan la pantalla de sobra y se preparan al instante. */
        const val PAGE = 30

        /** A cuántas filas del final se pide la siguiente tanda. */
        const val PRELOAD = 8

        /** Hay que moverse esto para que la lista se reordene por cercanía. */
        private const val RESORT_METERS = 25.0
        private const val QUERY = "query"
    }
}
