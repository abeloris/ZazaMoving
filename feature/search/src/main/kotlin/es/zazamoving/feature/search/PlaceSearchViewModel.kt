package es.zazamoving.feature.search

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.PlaceResult
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.search.StopSearch
import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.core.share.SharedLocation
import es.zazamoving.core.share.SharedLocationParser
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.ui.R
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.network.JourneyRemoteSource
import es.zazamoving.data.network.SharedLocationResolver
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.data.stops.StopsBoard
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Un resultado; el texto y el [PlacePoint] que se devuelve los pone la pantalla. */
sealed interface SearchHit {
    data object MyLocation : SearchHit

    data class Saved(val place: SavedPlace) : SearchHit

    data class StopHit(val stop: Stop) : SearchHit

    /** Dirección de Photon o Nominatim. */
    data class Address(val result: PlaceResult) : SearchHit

    /** Lo pegado de otra app (enlace de mapas, `geo:` o coordenadas). */
    data class Shared(val point: PlacePoint) : SearchHit
}

sealed interface SearchStatus {
    data object NothingFound : SearchStatus

    data object SharedNotFound : SearchStatus

    data class Failed(val error: DataError) : SearchStatus
}

data class PlaceSearchUiState(
    val hits: List<SearchHit> = emptyList(),
    val loading: Boolean = false,
    val status: SearchStatus? = null,
)

/**
 * Buscador de sitios: primero lo local (ubicaciones y paradas), debajo las direcciones
 * de Photon. Los argumentos llegan de quien lo abre ([ARG_MY_LOCATION]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlaceSearchViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    preferences: AppPreferences,
    private val board: StopsBoard,
    private val journeys: JourneyRemoteSource,
    private val sharedLocations: SharedLocationResolver,
) : ViewModel() {

    private val allowMyLocation = savedState.get<Boolean>(ARG_MY_LOCATION) ?: false

    val query: StateFlow<String> = savedState.getStateFlow(QUERY, "")

    /** Últimos resultados de Photon, con su texto normalizado para filtrarlos sin red. */
    private data class Remote(
        val hits: List<Pair<SearchHit, String>> = emptyList(),
        val loading: Boolean = false,
        val status: SearchStatus? = null,
        /** Con algo pegado, esto es todo lo que se enseña. */
        val shared: Boolean = false,
    )

    private val remote = MutableStateFlow(Remote())
    private var remoteJob: Job? = null

    /** Ubicaciones guardadas y paradas, fuera del hilo principal. */
    private val local = combine(query, preferences.savedPlaces, board.state) { text, saved, stops ->
        val query = TextNormalizer.normalize(text)
        buildList {
            val myLocation = TextNormalizer.normalize(context.getString(R.string.search_my_location))
            if (allowMyLocation && (query.isEmpty() || myLocation.contains(query))) add(SearchHit.MyLocation)
            saved.filter { query.isEmpty() || TextNormalizer.normalize(it.name).contains(query) }.forEach { add(SearchHit.Saved(it)) }
            if (query.length >= 2) {
                StopSearch.search(stops.allStops, text, TransportMode.entries.toSet(), stops.location, limit = 6)
                    .forEach { add(SearchHit.StopHit(it.stop)) }
            }
        }
    }.conflate().flowOn(Dispatchers.Default)

    val state: StateFlow<PlaceSearchUiState> = combine(query, local, remote) { text, localHits, found ->
        if (found.shared) return@combine PlaceSearchUiState(found.hits.map { it.first }, found.loading, found.status)
        // Lo de Photon que encaja con lo escrito ahora mismo.
        val terms = TextNormalizer.normalize(text).split(' ').filter { it.isNotEmpty() }
        val remoteHits = if (terms.isEmpty()) emptyList() else found.hits.filter { (_, haystack) -> terms.all { haystack.contains(it) } }.map { it.first }
        PlaceSearchUiState(localHits + remoteHits, found.loading, found.status)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaceSearchUiState())

    init {
        viewModelScope.launch { runCatching { journeys.warmUpPlaces() } }
        onQueryChanged(query.value, immediately = false)
    }

    fun setQuery(text: String) {
        savedState[QUERY] = text
        onQueryChanged(text, immediately = false)
    }

    /** "Buscar" en el teclado: sin esperar y también en Nominatim. */
    fun submit() = onQueryChanged(query.value, immediately = true)

    private fun onQueryChanged(text: String, immediately: Boolean) {
        if (showPasted(text)) return
        searchRemote(text, immediately)
    }

    private val near get() = board.location.value ?: Coordinates.ZARAGOZA_CENTRE

    /**
     * Algo pegado de otra app: `geo:41.65,-0.88?q=…` (lo que copia Google Maps), un enlace de
     * mapas o coordenadas. Sale como único resultado, sin buscarlo en Photon. Los enlaces
     * cortos se resuelven en un momento.
     */
    private fun showPasted(text: String): Boolean {
        val shared = SharedLocationParser.parse(text)
        if (shared == null || shared is SharedLocation.Query) return false
        remoteJob?.cancel()
        val label = context.getString(R.string.shared_place)
        fun show(point: PlacePoint?) {
            remote.value = Remote(
                hits = listOfNotNull(point?.let { SearchHit.Shared(it) to "" }),
                status = if (point == null) SearchStatus.SharedNotFound else null,
                shared = true,
            )
        }
        when (shared) {
            is SharedLocation.Point -> show(PlacePoint(shared.name.ifEmpty { label }, coordinatesText(shared.position), shared.position))
            is SharedLocation.NeedsRedirect -> {
                remote.value = Remote(loading = true, shared = true)
                remoteJob = viewModelScope.launch {
                    val point = sharedLocations.resolve(text, near, label)
                    show(point?.let { it.copy(detail = it.detail.ifEmpty { it.position?.let(::coordinatesText).orEmpty() }) })
                }
            }
            is SharedLocation.Query -> Unit
        }
        return true
    }

    private fun coordinatesText(position: Coordinates) =
        String.format(Locale.ROOT, "%.5f, %.5f", position.latitude, position.longitude)

    /** Espera a una pausa al escribir y pregunta a Photon. */
    private fun searchRemote(text: String, immediately: Boolean) {
        remoteJob?.cancel()
        val query = text.trim()
        if (query.length < MIN_REMOTE_CHARS) {
            remote.value = Remote()
            return
        }
        // Ya buscado antes: al instante y sin esperar a que se deje de escribir.
        if (!immediately) {
            journeys.cachedPlaces(query)?.let { cached ->
                showRemote(cached, query)
                return
            }
        }
        remote.value = remote.value.copy(shared = false, status = null)
        remoteJob = viewModelScope.launch {
            if (!immediately) delay(DEBOUNCE_MILLIS)
            remote.value = remote.value.copy(loading = true)
            val outcome = journeys.searchPlaces(query, near)
            // Al pulsar "Buscar", además Nominatim (solo entonces: sus normas no dejan buscar mientras se escribe).
            val more = if (immediately) journeys.searchMore(query) else emptyList()
            when (outcome) {
                is Outcome.Success -> showRemote(merge(outcome.value, more), query)
                is Outcome.Failure -> if (more.isNotEmpty()) {
                    showRemote(more, query)
                } else {
                    remote.value = remote.value.copy(loading = false, status = SearchStatus.Failed(outcome.error))
                }
            }
        }
    }

    /** Photon primero; de Nominatim, solo lo que no esté ya (mismo elemento de OSM o a menos de 40 m con el mismo nombre). */
    private fun merge(photon: List<PlaceResult>, nominatim: List<PlaceResult>): List<PlaceResult> =
        photon + nominatim.filter { extra ->
            photon.none { it.osmRef != null && it.osmRef == extra.osmRef } &&
                photon.none { it.name.equals(extra.name, ignoreCase = true) && it.position.distanceTo(extra.position) < 40 }
        }

    private fun showRemote(results: List<PlaceResult>, query: String) {
        remote.value = Remote(
            hits = results.map { SearchHit.Address(it) to TextNormalizer.normalize("${it.name} ${it.detail}") },
            status = if (results.isEmpty() && query.isNotEmpty()) SearchStatus.NothingFound else null,
        )
    }

    companion object {
        const val ARG_MY_LOCATION = "my_location"
        private const val QUERY = "query"

        /** Photon es un autocompletado: basta con esperar a la pausa entre dos letras. */
        private const val DEBOUNCE_MILLIS = 200L
        private const val MIN_REMOTE_CHARS = 3
    }
}
