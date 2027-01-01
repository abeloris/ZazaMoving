package es.zazamoving.data.stops

import es.zazamoving.core.DataError
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.stops.StopsUiState
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.StopRepository
import es.zazamoving.data.location.DeviceLocation
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Las paradas con tus favoritas, tu posición y cómo fue el último refresco: una sola
 * fuente para el mapa, Cerca, Favoritos y la ficha de parada.
 */
@Singleton
class StopsBoard @Inject constructor(
    private val repository: StopRepository,
    private val preferences: AppPreferences,
    arrivals: ArrivalsRepository,
    private val deviceLocation: DeviceLocation,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _location = MutableStateFlow<Coordinates?>(null)
    private val status = MutableStateFlow(RefreshStatus())

    private data class RefreshStatus(
        val refreshing: Boolean = false,
        val error: DataError? = null,
        val lastRefreshMillis: Long? = null,
        val failedModes: Set<TransportMode> = emptySet(),
    )

    /** La última posición (null sin permiso o sin leer aún). */
    val location: StateFlow<Coordinates?> = _location.asStateFlow()

    /** Cuándo llegó la última posición: una vieja no sirve para navegar. */
    @Volatile
    var lastFixMillis = 0L
        private set

    /** Sin búsqueda: cada pantalla pone la suya con `copy(query = …)`. */
    val state: StateFlow<StopsUiState> = combine(
        repository.stops,
        combine(preferences.visibleModes, preferences.ridingBike, ::Pair),
        preferences.favourites,
        _location,
        combine(status, arrivals.tramBoard, arrivals.tramBoardFailing, ::Triple),
    ) { stops, (modes, riding), favourites, position, (refresh, board, tramFailing) ->
        // Los minutos del tranvía van por su cuenta (cada 30 s): si fallan, también se cuenta como fallo del tranvía.
        val failed = if (tramFailing) refresh.failedModes + TransportMode.TRAM else refresh.failedModes
        StopsUiState(
            allStops = stops,
            visibleModes = modes,
            favourites = favourites,
            location = position,
            refreshing = refresh.refreshing,
            lastError = refresh.error,
            lastRefreshMillis = refresh.lastRefreshMillis,
            failedModes = failed,
            partialFailure = failed.isNotEmpty() && failed.size < TransportMode.entries.size,
            ridingBike = riding,
            tramTimes = board?.arrivals.orEmpty(),
        )
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), StopsUiState())

    private var refreshJob: Job? = null
    private var locationJob: Job? = null

    /** Refresca lo caducado; con [force], todo (tirar para actualizar). */
    @Synchronized
    fun refresh(force: Boolean = false) {
        if (refreshJob?.isActive == true) return
        refreshJob = scope.launch {
            status.value = status.value.copy(refreshing = true)
            val report = repository.refreshByMode(TransportMode.entries.toSet(), force)
            // Lo que no tocaba refrescar sigue como estaba: un fallo del tranvía no se "cura" porque ahora solo tocara Bizi.
            val stillFailing = (status.value.failedModes - report.attempted) + report.failed.keys
            status.value = RefreshStatus(
                refreshing = false,
                error = report.failed.values.firstOrNull() ?: status.value.error?.takeIf { stillFailing.isNotEmpty() },
                lastRefreshMillis = if (report.anySucceeded || report.attempted.isEmpty()) System.currentTimeMillis() else status.value.lastRefreshMillis,
                failedModes = stillFailing,
            )
        }
    }

    /** Empieza a seguir la posición (si hay permiso). */
    @Synchronized
    fun startLocation() {
        if (locationJob?.isActive == true || !deviceLocation.hasPermission()) return
        locationJob = scope.launch {
            deviceLocation.updates().collect {
                lastFixMillis = System.currentTimeMillis()
                _location.value = it
            }
        }
    }

    @Synchronized
    fun stopLocation() {
        locationJob?.cancel()
        locationJob = null
    }

    fun setModeVisible(mode: TransportMode, visible: Boolean) {
        scope.launch { preferences.setModeVisible(mode, visible) }
    }

    fun toggleFavourite(key: StopKey) {
        scope.launch { preferences.toggleFavourite(key) }
    }
}
