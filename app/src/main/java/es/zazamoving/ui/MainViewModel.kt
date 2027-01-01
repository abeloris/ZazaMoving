package es.zazamoving.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.appContainer
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.bus.LineRoute
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.GeoBounds
import es.zazamoving.core.geocode.Poi
import es.zazamoving.core.geocode.PoiDetails
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyCodec
import es.zazamoving.core.journey.PlanOptions
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.navigation.LiveDepartures
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.navigation.Onboard
import es.zazamoving.core.places.ImportPlan
import es.zazamoving.core.places.ImportedPlace
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.PlaceImport
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.stops.StopsUiState
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.MapFraming
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.navigation.NavEvent
import es.zazamoving.navigation.NavigationController
import es.zazamoving.navigation.NavigationService
import es.zazamoving.navigation.NavigationStatus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Un viaje elegido en el planificador, para dibujarlo en el mapa. Con
 * [navigating], se sigue con la posición (modo navegación).
 */
data class ShownJourney(val journey: Journey, val destination: String, val navigating: Boolean = false)

/** Una línea de bus elegida para ver su recorrido en el mapa. */
data class ShownLine(val line: String, val route: LineRoute? = null, val loading: Boolean = true, val error: DataError? = null)

/**
 * Estado compartido por el mapa, la lista y los favoritos (una sola fuente
 * para las tres pestañas).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = application.appContainer
    private val repository = container.stopRepository
    private val preferences = container.preferences

    private val board = container.stopsBoard

    /** Paradas, favoritas, posición y refresco: los mismos para todas las pestañas. */
    val state: StateFlow<StopsUiState> = board.state

    /** Guarda en las preferencias sin esperar (las pantallas se enteran por sus flows). */
    private fun save(change: suspend AppPreferences.() -> Unit) {
        viewModelScope.launch { preferences.change() }
    }

    /** Refresca lo caducado; con [force], todo (tirar para actualizar). */
    fun refresh(force: Boolean = false) = board.refresh(force)

    fun setModeVisible(mode: TransportMode, visible: Boolean) = board.setModeVisible(mode, visible)

    fun toggleFavourite(key: StopKey) = board.toggleFavourite(key)

    fun startLocation() = board.startLocation()

    fun stopLocation() = board.stopLocation()

    val currentLocation: Coordinates? get() = board.location.value

    fun saveFraming(framing: MapFraming) {
        getApplication<ZazaMovingApplication>().rememberFraming(framing)
        viewModelScope.launch { preferences.setMapFraming(framing) }
    }

    private val _shownJourney = MutableStateFlow<ShownJourney?>(null)
    val shownJourney: StateFlow<ShownJourney?> = _shownJourney.asStateFlow()

    /**
     * El viaje elegido se guarda en un fichero: sobrevive a cerrar la app (o a
     * que Android la mate yendo en el bus). Sólo lo quita la X de la tarjeta.
     */
    private val journeyFile = File(application.filesDir, "journey.json")

    fun showJourney(journey: Journey, destination: String) {
        _pickedPlace.value = null
        clearLine()
        stopNavigation(save = false)
        setJourney(ShownJourney(journey, destination))
    }

    fun clearJourney() {
        stopNavigation(save = false)
        setJourney(null)
    }

    private fun setJourney(value: ShownJourney?) {
        _shownJourney.value = value
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (value == null) {
                    journeyFile.delete()
                } else {
                    journeyFile.writeText(JourneyCodec.encode(value.journey, value.destination, value.navigating))
                }
            }
        }
    }

    private fun restoreJourney() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { JourneyCodec.decode(journeyFile.readText()) }.getOrNull() } ?: return@launch
            if (_shownJourney.value != null) return@launch
            val now = System.currentTimeMillis()
            // Un viaje ya pasado no se recupera (navegando se da más margen: el bus puede ir con retraso).
            val margin = if (saved.navigating) NAV_RESTORE_MARGIN_MILLIS else SHOWN_RESTORE_MARGIN_MILLIS
            if (saved.journey.endMillis + margin < now) {
                withContext(Dispatchers.IO) { journeyFile.delete() }
                return@launch
            }
            _shownJourney.value = ShownJourney(saved.journey, saved.destination, saved.navigating)
            if (saved.navigating) navigation.start(resume = true)
        }
    }

    // --- Modo navegación (la lógica está en NavigationController) ---

    private val navigation = NavigationController(
        application = application,
        scope = viewModelScope,
        preferences = preferences,
        stops = repository,
        arrivals = container.arrivalsRepository,
        location = board.location,
        lastFixMillis = { board.lastFixMillis },
        journey = { _shownJourney.value },
        setJourney = ::setJourney,
    )

    val navProgress: StateFlow<NavProgress?> get() = navigation.progress
    val navEvents: SharedFlow<NavEvent> get() = navigation.events
    val navOnboard: StateFlow<Onboard?> get() = navigation.onboard
    val navDepartures: StateFlow<LiveDepartures?> get() = navigation.departures

    /** El tramo que confirmaría el botón "He cogido la bici / Estoy en el bus" (null = sin botón). */
    fun navBoardTarget(): Int? = navigation.boardTarget()

    fun navBoard() = navigation.board()

    fun navLeaveBike() = navigation.leaveBike()

    fun startNavigation() {
        val shown = _shownJourney.value ?: return
        setJourney(shown.copy(navigating = true))
        navigation.start()
    }

    /**
     * La app se cierra del todo (p. ej. quitándola de recientes) navegando:
     * sin ella la notificación se quedaría congelada, así que se quita. El
     * viaje queda guardado y la navegación sigue al volver a abrir la app.
     */
    override fun onCleared() {
        board.stopLocation()
        if (_shownJourney.value?.navigating == true) {
            NavigationStatus.update(null)
            NavigationService.stop(getApplication())
        }
        super.onCleared()
    }

    fun stopNavigation(save: Boolean = true) {
        navigation.stop()
        val shown = _shownJourney.value
        if (save && shown != null && shown.navigating) setJourney(shown.copy(navigating = false))
    }

    private val _shownLine = MutableStateFlow<ShownLine?>(null)
    val shownLine: StateFlow<ShownLine?> = _shownLine.asStateFlow()
    private var lineJob: Job? = null

    /** Dibuja en el mapa el recorrido de una línea de bus (sustituye a la ruta o al sitio marcados). */
    fun showLine(line: String) {
        // La ruta elegida no se pierde: su tarjeta vuelve al cerrar la línea.
        _pickedPlace.value = null
        lineJob?.cancel()
        _shownLine.value = ShownLine(line)
        lineJob = viewModelScope.launch {
            _shownLine.value = when (val result = container.lineRoutes.route(line)) {
                is Outcome.Success -> ShownLine(line, result.value, loading = false)
                is Outcome.Failure -> ShownLine(line, loading = false, error = result.error)
            }
        }
    }

    fun clearLine() {
        lineJob?.cancel()
        _shownLine.value = null
    }

    /** Sitio buscado en el mapa: se marca y se ofrece ir o guardarlo. */
    private val _pickedPlace = MutableStateFlow<PlacePoint?>(null)
    val pickedPlace: StateFlow<PlacePoint?> = _pickedPlace.asStateFlow()

    fun pickPlace(point: PlacePoint?) {
        nameJob?.cancel()
        detailsJob?.cancel()
        _pickedDetails.value = null
        if (point != null) clearLine()
        _pickedPlace.value = point
        val ref = point?.osmRef ?: return
        detailsJob = viewModelScope.launch {
            val details = container.pois.details(ref) ?: return@launch
            if (_pickedPlace.value?.osmRef == ref) _pickedDetails.value = details
        }
    }

    private var nameJob: Job? = null

    /**
     * Punto pulsado en el mapa: se marca al momento con [placeholder] y, en
     * cuanto Photon dice qué calle es, se le pone el nombre. Se queda la
     * posición pulsada, no la que devuelve Photon.
     */
    fun pickMapPoint(position: Coordinates, placeholder: String) {
        val point = PlacePoint(placeholder, "", position)
        pickPlace(point)
        nameJob = viewModelScope.launch {
            val found = container.journeys.nameOf(position) ?: return@launch
            if (_pickedPlace.value == point) _pickedPlace.value = point.copy(name = found.name, detail = found.detail)
        }
    }

    // --- Comercios y sitios de OSM ---

    val showPois: StateFlow<Boolean> = preferences.showPois.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setShowPois(value: Boolean) = save { setShowPois(value) }

    private val _pois = MutableStateFlow<List<Poi>>(emptyList())
    val pois: StateFlow<List<Poi>> = _pois.asStateFlow()
    private var poisJob: Job? = null

    /**
     * Al parar el mapa: con zoom de calle (y la opción puesta), los sitios de
     * alrededor; si no, ninguno (siguen en la caché para luego).
     */
    fun onMapSettled(centre: Coordinates, zoom: Double) {
        poisJob?.cancel()
        if (zoom < POI_MIN_ZOOM || !showPois.value) {
            _pois.value = emptyList()
            return
        }
        poisJob = viewModelScope.launch { container.pois.around(centre)?.let { _pois.value = it } }
    }

    /** Horario, teléfono… del sitio marcado, si es de OSM (llega un poco después). */
    private val _pickedDetails = MutableStateFlow<PoiDetails?>(null)
    val pickedDetails: StateFlow<PoiDetails?> = _pickedDetails.asStateFlow()
    private var detailsJob: Job? = null

    /** Un sitio al que llevar la cámara (de una ubicación compartida); el mapa lo consume. */
    private val _focusRequest = MutableStateFlow<Coordinates?>(null)
    val focusRequest: StateFlow<Coordinates?> = _focusRequest.asStateFlow()

    fun consumeFocusRequest() {
        _focusRequest.value = null
    }

    /**
     * Abre en el mapa lo que otra app ha compartido. Llama a [onResult] con
     * false si no había ninguna ubicación reconocible.
     */
    fun openShared(text: String, fallbackName: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val near = board.location.value ?: Coordinates.ZARAGOZA_CENTRE
            val point = container.sharedLocations.resolve(text, near, fallbackName)
            if (point?.position == null) {
                onResult(false)
                return@launch
            }
            pickPlace(point)
            _focusRequest.value = point.position
            onResult(true)
        }
    }

    val savedPlaces: StateFlow<List<SavedPlace>> =
        preferences.savedPlaces.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun addPlace(
        name: String,
        position: Coordinates,
        zoom: Double,
        icon: String = SavedPlace.DEFAULT_ICON,
        folder: String = "",
        address: String = "",
    ) {
        val place = SavedPlace(
            id = System.currentTimeMillis().toString(36),
            name = SavedPlace.cleanName(name),
            position = position,
            zoom = zoom,
            icon = icon,
            folder = SavedPlace.cleanName(folder),
            address = SavedPlace.cleanAddress(address),
        )
        viewModelScope.launch { preferences.addPlace(place) }
    }

    /** Prepara la importación de un fichero con lo guardado ahora; se guarda con [importPlaces]. */
    fun planImport(imported: List<ImportedPlace>, area: GeoBounds, unnamed: String): ImportPlan {
        val stamp = System.currentTimeMillis().toString(36)
        return PlaceImport.plan(imported, savedPlaces.value, folderNames, area, unnamed) { "$stamp-$it" }
    }

    fun importPlaces(plan: ImportPlan) = save { importPlaces(plan.places, plan.newFolders) }

    /** Deshace [importPlaces]: quita esos sitios y las carpetas que creó (si se han quedado vacías). */
    fun undoImport(plan: ImportPlan) = save { undoImport(plan.places.map { it.id }.toSet(), plan.newFolders) }

    /** Carpetas en orden (también las vacías). */
    val folders: StateFlow<List<PlaceFolder>> =
        preferences.folders.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val folderNames: List<String> get() = folders.value.map { it.name }

    fun folderIcon(name: String): String? = folders.value.firstOrNull { it.name == name }?.icon

    fun setFolderIcon(folder: String, icon: String) = save { setFolderIcon(folder, icon) }

    fun addFolder(name: String) = save { addFolder(name) }

    fun renameFolder(old: String, new: String) = save { renameFolder(old, new) }

    fun updatePlace(id: String, name: String, icon: String, folder: String) = save { updatePlace(id, SavedPlace.cleanName(name), icon, SavedPlace.cleanName(folder)) }

    val placesAsButtons: StateFlow<Boolean> =
        preferences.placesAsButtons.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val placesCollapsed: StateFlow<Boolean> =
        preferences.placesCollapsed.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setPlacesCollapsed(value: Boolean) = save { setPlacesCollapsed(value) }

    fun setPlacesAsButtons(value: Boolean) = save { setPlacesAsButtons(value) }

    val planOptions: StateFlow<PlanOptions> =
        preferences.planOptions.stateIn(viewModelScope, SharingStarted.Eagerly, PlanOptions())

    fun setWalkingPace(pace: WalkingPace) = save { setWalkingPace(pace) }

    fun setAccessibleRoutes(value: Boolean) = save { setAccessibleRoutes(value) }

    fun setPreferBikeLanes(value: Boolean) = save { setPreferBikeLanes(value) }

    fun setRidingBike(value: Boolean) = save { setRidingBike(value) }

    val connectionDiagnostics: StateFlow<Boolean> =
        preferences.connectionDiagnostics.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setConnectionDiagnostics(value: Boolean) = save { setConnectionDiagnostics(value) }

    val smartBiziStations: StateFlow<Boolean> = preferences.smartBiziStations.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val biziPass: StateFlow<BiziPass> = preferences.biziPass.stateIn(viewModelScope, SharingStarted.Eagerly, BiziPass.YEAR_OR_MONTH)
    val navKeepScreenOn: StateFlow<Boolean> = preferences.navKeepScreenOn.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setSmartBiziStations(value: Boolean) = save { setSmartBiziStations(value) }

    fun setBiziPass(pass: BiziPass) = save { setBiziPass(pass) }

    fun setNavKeepScreenOn(value: Boolean) = save { setNavKeepScreenOn(value) }

    val navHideTabs: StateFlow<Boolean> = preferences.navHideTabs.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setNavHideTabs(value: Boolean) = save { setNavHideTabs(value) }

    val navTilt3d: StateFlow<Boolean> = preferences.navTilt3d.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setNavTilt3d(value: Boolean) = save { setNavTilt3d(value) }

    /** true sólo la primera vez que se empieza a navegar (para explicar la tarjeta). */
    suspend fun consumeNavIntro(): Boolean {
        if (preferences.navIntroShown.first()) return false
        preferences.setNavIntroShown()
        return true
    }

    init {
        restoreJourney()
    }

    /** Navegando, la posición sigue con la app en segundo plano (el servicio la mantiene viva). */
    val keepsLocationInBackground: Boolean get() = _shownJourney.value?.navigating == true

    private companion object {
        /** Desde este zoom (calle) se enseñan los comercios. */
        const val POI_MIN_ZOOM = 17.0

        const val SHOWN_RESTORE_MARGIN_MILLIS = 30 * 60_000L
        const val NAV_RESTORE_MARGIN_MILLIS = 2 * 60 * 60_000L
    }
}
