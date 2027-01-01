package es.zazamoving.feature.favourites

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.places.PlaceExport
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.stops.StopsUiState
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.stops.StopsBoard
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FavouritesTab { STOPS, PLACES }

/** Lo que se sabe en directo de un poste de bus favorito. */
@Immutable
data class LiveTimes(val arrivals: StopArrivals? = null, val error: DataError? = null, val loading: Boolean = true)

/** Una favorita con lo que se sabe en directo de ella (los buses; tranvía y Bizi vienen en [item]). */
@Immutable
data class FavouriteCard(val item: StopItem, val live: LiveTimes?)

@Immutable
data class FavouriteStopsState(
    val cards: List<FavouriteCard> = emptyList(),
    /** Cuántas hay sin contar la búsqueda. */
    val total: Int = 0,
    val nearbyFirst: Boolean = true,
    val refreshing: Boolean = false,
    val ready: Boolean = false,
)

@Immutable
data class PlacesState(
    val places: List<SavedPlace> = emptyList(),
    val folders: List<PlaceFolder> = emptyList(),
    val ready: Boolean = false,
)

/** Un aviso abajo; los de borrar, con "Deshacer". */
sealed interface Notice {
    /** Lo que llega de fuera (exportar, guardar un sitio), ya escrito. */
    data class Text(val text: String) : Notice

    data class PlaceDeleted(val name: String, val undo: () -> Unit) : Notice

    data class FolderDeleted(val name: String, val undo: () -> Unit) : Notice

    /** Al arrastrar una parada ordenada por cercanía. */
    data object SortedMine : Notice
}

/**
 * Favoritos: tus paradas como panel de llegadas (por cercanía o en tu orden) y las
 * ubicaciones guardadas, cada cosa en su pestaña y con su buscador.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FavouritesViewModel @Inject constructor(
    private val board: StopsBoard,
    private val preferences: AppPreferences,
    private val arrivals: ArrivalsRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    val tab: StateFlow<FavouritesTab> = savedState.getStateFlow(TAB, FavouritesTab.STOPS)
    val stopQuery: StateFlow<String> = savedState.getStateFlow(STOP_QUERY, "")
    val placeQuery: StateFlow<String> = savedState.getStateFlow(PLACE_QUERY, "")

    private val visible = MutableStateFlow(true)
    private val pulled = MutableStateFlow(false)
    private val live = MutableStateFlow<Map<StopKey, LiveTimes>>(emptyMap())

    /** Las paradas solo se calculan y actualizan con su pestaña a la vista. */
    private val stopsShown: Flow<Boolean> = combine(visible, tab) { shown, current -> shown && current == FavouritesTab.STOPS }
        .distinctUntilChanged()

    val stops: StateFlow<FavouriteStopsState> = stopsShown
        .flatMapLatest { shown ->
            if (!shown) {
                emptyFlow()
            } else {
                combine(board.state, stopQuery, preferences.favouritesOrder, preferences.favouritesNearbyFirst, combine(live, pulled, ::Pair)) {
                    state, text, order, nearby, (times, pulled) -> favourites(state, text, order, nearby, times, pulled)
                }
            }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavouriteStopsState())

    val places: StateFlow<PlacesState> = combine(preferences.savedPlaces, preferences.folders) { saved, folders ->
        PlacesState(saved, folders, ready = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlacesState())

    private val _notices = Channel<Notice>(Channel.BUFFERED)
    val notices: Flow<Notice> = _notices.receiveAsFlow()

    init {
        board.state.onEach { if (!it.refreshing) pulled.value = false }.launchIn(viewModelScope)
        // Tiempos de los buses favoritos cada 30 s, solo con la pestaña a la vista; si cambian las favoritas, enseguida.
        viewModelScope.launch {
            stopsShown.flatMapLatest { shown -> if (shown) board.state.map { favouriteBusStops(it) } else flowOf(emptyList()) }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collectLatest { buses ->
                    while (buses.isNotEmpty()) {
                        refreshTimes(buses)
                        delay(BOARD_REFRESH_MILLIS)
                    }
                }
        }
    }

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    fun setTab(value: FavouritesTab) {
        savedState[TAB] = value
    }

    fun setStopQuery(text: String) {
        savedState[STOP_QUERY] = text
    }

    fun setPlaceQuery(text: String) {
        savedState[PLACE_QUERY] = text
    }

    fun notify(text: String) {
        _notices.trySend(Notice.Text(text))
    }

    /** Tirar para actualizar: las paradas y los tiempos de los buses. */
    fun refresh() {
        pulled.value = true
        board.refresh(force = true)
        viewModelScope.launch { refreshTimes(favouriteBusStops(board.state.value), force = true) }
    }

    fun setNearbyFirst(value: Boolean) = save { setFavouritesNearbyFirst(value) }

    /** Orden nuevo tras arrastrar: se guarda y desde ese momento manda "tu orden". */
    fun reorderStops(keys: List<String>) {
        if (stops.value.nearbyFirst) _notices.trySend(Notice.SortedMine)
        save {
            setFavouritesOrder(keys)
            setFavouritesNearbyFirst(false)
        }
    }

    fun toggleFavourite(key: StopKey) = board.toggleFavourite(key)

    fun reorderPlaces(order: List<Pair<String, String>>) = save { reorderPlaces(order) }

    fun orderFolders(names: List<String>) = save { orderFolders(names) }

    fun deleteFolder(name: String) = save { deleteFolder(name) }

    /** Borra la carpeta y sus sitios; "Deshacer" vuelve todo como estaba. */
    fun deleteFolderWithPlaces(name: String) {
        val (places, folders) = places.value.let { it.places to it.folders }
        save { deleteFolderWithPlaces(name) }
        _notices.trySend(Notice.FolderDeleted(name) { save { restorePlaces(folders, places) } })
    }

    /** "Deshacer" la devuelve con el mismo id (al final). */
    fun removePlace(place: SavedPlace) {
        save { removePlace(place.id) }
        _notices.trySend(Notice.PlaceDeleted(place.name) { save { addPlace(place) } })
    }

    /** Las ubicaciones en KMZ (todas, o las de [folder]), para copia de seguridad o para CoMaps. */
    fun exportPlaces(folder: String?): ByteArray? {
        val state = places.value
        val chosen = state.places.filter { folder == null || it.folder == folder }
        return if (chosen.isEmpty()) null else PlaceExport.kmz(chosen, state.folders.map { it.name })
    }

    private fun save(change: suspend AppPreferences.() -> Unit) {
        viewModelScope.launch { preferences.change() }
    }

    private suspend fun refreshTimes(stops: List<BusStop>, force: Boolean = false) = coroutineScope {
        stops.map { stop ->
            async {
                live.update { it + (stop.key to (it[stop.key]?.copy(loading = true) ?: LiveTimes())) }
                val result = arrivals.arrivals(stop, force)
                live.update { map ->
                    val next = when (result) {
                        is Outcome.Success -> LiveTimes(result.value, null, loading = false)
                        // "Sin tiempos" deja sin valor los de antes; otro fallo los conserva junto al error.
                        is Outcome.Failure -> if (result.error is DataError.NoLiveTimes) {
                            LiveTimes(null, result.error, loading = false)
                        } else {
                            (map[stop.key] ?: LiveTimes()).copy(error = result.error, loading = false)
                        }
                    }
                    map + (stop.key to next)
                }
            }
        }.awaitAll()
    }

    private fun favourites(
        state: StopsUiState,
        text: String,
        order: List<String>,
        nearbyFirst: Boolean,
        times: Map<StopKey, LiveTimes>,
        pulled: Boolean,
    ): FavouriteStopsState {
        val byDistance = state.favouriteItems()
        // En tu orden: las que no tienen sitio (recién añadidas) al final, por cercanía.
        val all = if (nearbyFirst) {
            byDistance
        } else {
            val index = order.withIndex().associate { (i, key) -> key to i }
            byDistance.sortedBy { index[it.stop.key.encode()] ?: Int.MAX_VALUE }
        }
        val terms = TextNormalizer.normalize(text).split(' ').filter { it.isNotEmpty() }
        val items = if (terms.isEmpty()) {
            all
        } else {
            all.filter { item -> TextNormalizer.normalize(item.stop.name).let { name -> terms.all { it in name } } }
        }
        return FavouriteStopsState(items.map { FavouriteCard(it, times[it.stop.key]) }, all.size, nearbyFirst, pulled && state.refreshing, ready = true)
    }

    /** Postes de bus favoritos con tiempos en directo (los rurales no los tienen), como mucho [MAX_BOARD]. */
    private fun favouriteBusStops(state: StopsUiState): List<BusStop> =
        state.allStops.asSequence()
            .filter { it.key in state.favourites }
            .filterIsInstance<BusStop>()
            .filter { !it.isRural }
            .take(MAX_BOARD)
            .toList()

    private companion object {
        const val TAB = "tab"
        const val STOP_QUERY = "stop_query"
        const val PLACE_QUERY = "place_query"

        /** Cada cuánto se piden los tiempos de los buses favoritos con la pestaña a la vista. */
        const val BOARD_REFRESH_MILLIS = 30_000L

        /** Como mucho, tantos postes a la vez (cada uno es una petición). */
        const val MAX_BOARD = 12
    }
}
