package es.zazamoving.ui.map

import android.graphics.RectF
import android.os.Bundle
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import es.zazamoving.R
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.appContainer
import es.zazamoving.core.bus.LineRoute
import es.zazamoving.core.geo.CameraLimits
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.ScreenBounds
import es.zazamoving.core.geocode.PoiCategory
import es.zazamoving.core.geocode.PoiDetails
import es.zazamoving.core.journey.JourneyStops
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.navigation.BiziFare
import es.zazamoving.core.navigation.LiveDepartures
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.navigation.Onboard
import es.zazamoving.core.net.FeatureSummary
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.stops.StopsUiState
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.transport.biziByNumber
import es.zazamoving.core.ui.Texts
import es.zazamoving.data.MapFraming
import es.zazamoving.data.network.ConnectionLog
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.feature.map.BoardButton
import es.zazamoving.feature.map.LineCard
import es.zazamoving.feature.map.MapCards
import es.zazamoving.feature.map.MapCardsActions
import es.zazamoving.feature.map.MapCardsState
import es.zazamoving.feature.map.MapControls
import es.zazamoving.feature.map.MapControlsActions
import es.zazamoving.feature.map.MapControlsState
import es.zazamoving.feature.map.MapHint
import es.zazamoving.feature.map.MapTopActions
import es.zazamoving.feature.map.MapTopBar
import es.zazamoving.feature.map.MapTopState
import es.zazamoving.feature.map.NavCard
import es.zazamoving.feature.map.PickedCard
import es.zazamoving.feature.map.RouteCard
import es.zazamoving.feature.map.StatusPill
import es.zazamoving.feature.map.Timeline
import es.zazamoving.navigation.NavEvent
import es.zazamoving.navigation.NavExtras
import es.zazamoving.navigation.NavTexts
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.PlaceRequest
import es.zazamoving.ui.ShownJourney
import es.zazamoving.ui.ShownLine
import es.zazamoving.ui.common.isNightMode
import es.zazamoving.ui.journey.JourneyViews
import es.zazamoving.ui.places.PlaceDialogs
import es.zazamoving.ui.places.PlaceInfoSheet
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import es.zazamoving.core.designsystem.R as DR
import es.zazamoving.core.ui.R as UiR

@OptIn(ExperimentalCoroutinesApi::class)
class MapController(
    private val activity: MainActivity,
    private val viewModel: MainViewModel,
    savedState: Bundle?,
) : DefaultLifecycleObserver {

    /** Lo de arriba del mapa (búsqueda, filtros, estado, avisos), en Compose. */
    private val top = MapTopState()

    /** Los botones de abajo (ubicaciones, bici / P, brújula, "Mi ubicación"), en Compose. */
    private val controls = MapControlsState()

    /** La tarjeta de abajo (sitio, línea o ruta), en Compose. */
    private val cards = MapCardsState()

    /** El mapa: una sola vista para toda la vida de la actividad (cambiar de pestaña no lo recarga). */
    val mapView = MapView(activity)
    private var destroyed = false

    /** Dónde está la tarjeta de abajo en la ventana y cuánto mide (ver updateMapPadding). */
    private var cardsTop = 0
    private var cardsHeight = 0

    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var lastState: StopsUiState? = null
    private var centreOnNextFix = false
    private var pendingFocus: String? = null
    private var pendingPlace: SavedPlace? = null
    private var journey: ShownJourney? = null
    private var picked: PlacePoint? = null
    private var placesControl: PlacesControl? = null
    private val places: List<SavedPlace> get() = placesControl?.places.orEmpty()

    /** Paradas de la ruta en pantalla: se ven aunque su modo esté oculto. */
    private var routeStops: Set<StopKey> = emptySet()

    /** Línea de bus con su recorrido dibujado, y sus postes (siempre visibles, como los de una ruta). */
    private var line: ShownLine? = null
    private var lineStops: Set<StopKey> = emptySet()
    private var journeyStops: Set<StopKey> = emptySet()

    /** Lo último que se mandó a cada fuente (paradas y si se llevaba bici), para no reescribir una que no ha cambiado. */
    private val renderedByMode = mutableMapOf<TransportMode, Pair<List<Stop>, Boolean>>()
    private val renderJobs = mutableMapOf<TransportMode, Job>()

    private fun getString(@StringRes id: Int, vararg args: Any): String = activity.getString(id, *args)
    private val resources get() = activity.resources

    /** Se llama al final de la construcción (ver el `init` del final), con todo ya inicializado. */
    private fun setUp(savedState: Bundle?) {
        mapView.onCreate(savedState)
        mapView.getMapAsync { mapLibreMap ->
            map = mapLibreMap
            headingCamera = HeadingCamera(mapLibreMap) { gestures?.touching == 0 }
            // Se gira con dos dedos; la brújula propia (abajo) devuelve el norte arriba.
            mapLibreMap.uiSettings.isRotateGesturesEnabled = true
            mapLibreMap.uiSettings.isCompassEnabled = false
            // Inclinar con dos dedos (arriba/abajo) enseña los edificios en 3D; la brújula lo deja plano.
            mapLibreMap.uiSettings.isTiltGesturesEnabled = true
            gestures = MapGestures(
                mapLibreMap,
                resources.displayMetrics.density,
                onTilt = ::render3d,
                onTiltEnd = { onCameraIdle(mapLibreMap) },
                onRotateStart = {
                    if (headingMode) {
                        headingByNavigation = false
                        setHeadingMode(false)
                        showHint(getString(UiR.string.map_heading_off), R.drawable.ic_compass)
                    }
                },
            )
            tunePerformance(mapLibreMap)
            mapLibreMap.addOnCameraMoveListener {
                renderCompass(mapLibreMap.cameraPosition.bearing)
                renderLocateButton()
                render3d()
            }
            // Navegando o con la brújula, mover el mapa con el dedo deja de seguir la
            // posición (el botón de ubicación la recupera); el giro con la brújula sigue.
            mapLibreMap.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) following = false
            }
            // El mapa no sale de Zaragoza: fuera no hay teselas, ni paradas, ni Bizi.
            applyMinZoom(mapLibreMap)
            mapView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> map?.let { applyMinZoom(it) } }
            // El centro no sale de la zona con teselas (MapLibre lo frena mientras se arrastra);
            // keepInsideArea solo corrige los bordes al soltar.
            val area = MapStyleLoader.TILES_AREA
            mapLibreMap.setLatLngBoundsForCameraTarget(
                LatLngBounds.from(area.north, area.east, area.south, area.west),
            )
            mapLibreMap.addOnCameraIdleListener {
                // Por si un gesto no avisó de su final: quieto el mapa, nadie lo está moviendo.
                gestures?.touching = 0
                onCameraIdle(mapLibreMap)
            }
            val framing = (activity.application as ZazaMovingApplication).startup.framing
            val centre = framing?.centre ?: Coordinates.ZARAGOZA_CENTRE
            mapLibreMap.cameraPosition = CameraPosition.Builder()
                .target(LatLng(centre.latitude, centre.longitude))
                .zoom(framing?.zoom ?: 13.0)
                .build()
            pendingPlace?.let { moveTo(it, animate = false) }
            // Una ubicación compartida que llegó antes de que el mapa estuviera listo.
            viewModel.focusRequest.value?.let { target ->
                viewModel.consumeFocusRequest()
                mapLibreMap.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(target.latitude, target.longitude), 17.0))
            }
            loadStyle(mapLibreMap)
            renderCompassMode()
            mapLibreMap.addOnMapClickListener { point ->
                // En la pantalla de bloqueo sólo se ve la ruta: lo demás, tras desbloquear.
                if (locked) {
                    whenUnlocked { onMapTapped(mapLibreMap, point) }
                    true
                } else {
                    onMapTapped(mapLibreMap, point)
                }
            }
            // Mantener pulsado marca el punto y ofrece cómo llegar o guardarlo.
            mapLibreMap.addOnMapLongClickListener { point ->
                if (locked) return@addOnMapLongClickListener false
                mapView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                viewModel.pickMapPoint(Coordinates(point.latitude, point.longitude), getString(UiR.string.map_point))
                true
            }
        }

        placesControl = PlacesControl(activity, controls, viewModel, ::focusPlace, { text, icon -> showHint(text, icon) }, ::saveCurrentView)
        val placesControl = placesControl!!
        activity.lifecycle.addObserver(this)

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.state.collect { state ->
                        top.visibleModes = state.visibleModes
                        lastState = state
                        render(state)
                    }
                }
                launch {
                    combine(viewModel.connectionDiagnostics, ConnectionLog.state) { on, stats ->
                        if (on) FeatureSummary.of(stats) else null
                    }.collect(::renderConnection)
                }
                launch {
                    viewModel.savedPlaces.collect {
                        placesControl.places = it
                        renderPlaces()
                        placesControl.render()
                    }
                }
                launch {
                    viewModel.folders.collect { placesControl.render() }
                }
                launch {
                    viewModel.placesAsButtons.collect {
                        placesControl.asButtons = it
                        placesControl.render()
                    }
                }
                launch {
                    viewModel.placesCollapsed.collect {
                        placesControl.collapsed = it
                        placesControl.render()
                    }
                }
                launch {
                    viewModel.pickedPlace.collect {
                        picked = it
                        renderPicked()
                    }
                }
                launch { viewModel.pickedDetails.collect(::renderPickedDetails) }
                launch { viewModel.pois.collect { pois -> style?.let { PoiLayer.render(it, pois) } } }
                launch { viewModel.showPois.collect { onMapSettled() } }
                launch {
                    viewModel.shownLine.collect {
                        // Se encuadra al llegar el recorrido, no al pedirlo (aún no hay nada que encuadrar).
                        val fit = it?.route != null && it.route != line?.route
                        line = it
                        renderLine(fit)
                        lineStops = it?.route?.let { route -> lineStopKeys(route) }.orEmpty()
                        routeStops = journeyStops + lineStops
                        lastState?.let { state -> render(state) }
                    }
                }
                launch {
                    // La brújula del móvil sólo mientras se ve el mapa (en otras pestañas, nada de sensor).
                    mapVisible.flatMapLatest { visible ->
                        if (visible) heading.updates { viewModel.currentLocation } else flowOf(null)
                    }.collect(::onHeading)
                }
                launch {
                    // Navegando (y con "Ocultar pestañas" en ajustes), fuera también la barra de búsqueda: más mapa.
                    combine(viewModel.shownJourney, viewModel.navHideTabs) { shown, hide -> hide && shown?.navigating == true }
                        .collect { hidden ->
                            // Los filtros (y la píldora de estado) también: navegando no se cambia qué se ve.
                            if (!locked) top.hidden = hidden
                        }
                }
                launch {
                    viewModel.focusRequest.collect { target ->
                        if (target != null && map != null) {
                            viewModel.consumeFocusRequest()
                            centreOn(target, 17.0)
                        }
                    }
                }
                launch {
                    viewModel.navProgress.collect {
                        val changed = it?.legIndex != progress?.legIndex || it?.phase != progress?.phase || it?.upcomingStops != progress?.upcomingStops
                        progress = it
                        renderNavigation()
                        // Sólo si cambia de parada o de tramo: no en cada lectura del GPS.
                        if (changed) renderRoute()
                    }
                }
                launch {
                    viewModel.navEvents.collect(::onNavEvent)
                }
                launch {
                    viewModel.navOnboard.collect {
                        onboard = it
                        renderUser()
                        renderNavigation()
                    }
                }
                launch {
                    viewModel.navDepartures.collect {
                        departures = it
                        renderNavigation()
                    }
                }
                launch {
                    // El cronómetro de la bici y "llevas N min" en la tarjeta avanzan aunque no te muevas.
                    viewModel.shownJourney.flatMapLatest { shown ->
                        if (shown?.navigating == true) tickerFlow(CARD_TICK_MS) else flowOf()
                    }.collect { renderNavigation() }
                }
                launch {
                    activity.lockScreen.collect { renderLocked(it) }
                }
                launch {
                    viewModel.shownJourney.collect {
                        // Se encuadra al elegir otra ruta; no al empezar a navegar ni al cambiar de estación Bizi por el camino.
                        val isNew = it != null && it.journey != journey?.journey && !it.navigating
                        onNavigatingChanged(journey?.navigating == true, it?.navigating == true)
                        journey = it
                        val window = activity.window
                        if (it?.navigating == true && viewModel.navKeepScreenOn.value) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                        renderJourney(fitCamera = isNew)
                        journeyStops = it?.journey?.let { shown -> JourneyStops.keysFor(shown, lastState?.allStops.orEmpty()) }.orEmpty()
                        routeStops = journeyStops + lineStops
                        lastState?.let { state -> render(state) }
                    }
                }
            }
        }
    }

    private val topActions = MapTopActions(
        search = { activity.openPlaceSearch(PlaceRequest.MAP, getString(UiR.string.search_place_hint), allowMyLocation = false) },
        directions = { activity.openJourney(to = null) },
        setModeVisible = viewModel::setModeVisible,
        status = ::onStatusTapped,
        connection = { activity.openConnection() },
    )

    private val controlsActions = MapControlsActions(
        places = { placesControl?.onButtonTapped() },
        riding = ::toggleRiding,
        compass = ::onCompassTapped,
        locate = ::onLocateTapped,
    )

    private val cardsActions = MapCardsActions(
        closePicked = { viewModel.pickPlace(null) },
        pickedDirections = { picked?.let { activity.openJourney(to = it) } },
        savePicked = { picked?.let { savePicked(it) } },
        pickedMore = {
            picked?.let { PlaceInfoSheet.show(activity, it, getString(UiR.string.map_point), viewModel.pickedDetails.value) }
        },
        closeLine = viewModel::clearLine,
        closeRoute = { whenUnlocked { viewModel.clearJourney() } },
        navigate = { if (journey?.navigating != true) startNavigation() },
        // Terminar siempre pregunta (o, sobre la pantalla de bloqueo, pide desbloquear).
        endNavigation = { activity.confirmEndNavigation() },
        board = ::onBoardTapped,
        toggleSteps = { cards.stepsOpen = !cards.stepsOpen },
    )

    /** El mapa con lo de encima: búsqueda y filtros arriba; botones y tarjeta abajo. */
    @Composable
    fun Content(modifier: Modifier = Modifier) {
        Box(modifier.fillMaxSize()) {
            AndroidView(factory = { mapView.apply { (parent as? ViewGroup)?.removeView(this) } }, Modifier.fillMaxSize())
            MapTopBar(top, topActions, Modifier.align(Alignment.TopCenter))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                MapControls(controls, controlsActions, Modifier.align(Alignment.End))
                // Lo que tapa la tarjeta de la ruta (más con los pasos abiertos) no cuenta como mapa visible.
                MapCards(
                    cards,
                    cardsActions,
                    Modifier.onGloballyPositioned {
                        cardsTop = it.positionInWindow().y.toInt()
                        cardsHeight = it.size.height
                        updateMapPadding()
                    },
                )
            }
        }
    }

    /** El sitio elegido en el buscador del mapa. */
    fun onSearchResult(point: PlacePoint) {
        viewModel.pickPlace(point)
        point.position?.let { centreOn(it, 16.5) }
    }

    /**
     * El mapa base va dentro de la app (ver MapStyleLoader): se prepara fuera
     * del hilo principal porque la primera vez copia las teselas. El tema se
     * elige en ajustes; al cambiarlo se recrea la actividad y se vuelve a pasar por aquí.
     */
    private fun loadStyle(mapLibreMap: MapLibreMap) {
        val night = activity.isNightMode
        val themed = activity
        activity.lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) { MapStyleLoader.load(themed) }
            applyStyle(mapLibreMap, Style.Builder().fromJson(json), night)
        }
    }

    private fun applyStyle(mapLibreMap: MapLibreMap, builder: Style.Builder, night: Boolean) {
        mapLibreMap.setStyle(builder) { loaded ->
            if (destroyed) return@setStyle
            val context = activity
            MapStyleLoader.installImages(loaded, context)
            PoiLayer.install(loaded, context) // debajo de las paradas
            StopMarkers.install(loaded, context, night)
            LineLayers.install(loaded, night) // debajo de la ruta y de las paradas
            RouteLayers.install(loaded, context, night)
            TramTimesLayer.install(loaded, context, night)
            style = loaded
            shown3d = null
            render3d()
            renderedByMode.clear()
            lastState?.let { render(it) }
            renderPlaces()
            renderPicked()
            renderUser()
            PoiLayer.render(loaded, viewModel.pois.value)
            renderJourney(fitCamera = false)
            renderLine(fitCamera = false)
            pendingFocus?.let { focusStop(it) }
        }
    }

    /**
     * Zoom mínimo: el que hace que Zaragoza llene la pantalla. Sólo depende del
     * tamaño del mapa, así que se calcula al abrirlo o al girar el móvil, nunca
     * durante un movimiento.
     */
    private fun applyMinZoom(map: MapLibreMap) {
        val view = mapView
        if (view.width == 0 || view.height == 0) return
        map.setMinZoomPreference(cameraLimits(map, view.width, view.height).minZoom)
    }

    /**
     * Al acabar un movimiento, devuelve la vista dentro de Zaragoza. Se corrige al
     * final porque cambiar el límite a mitad de una animación la corta.
     */
    private fun keepInsideArea(map: MapLibreMap) {
        val view = mapView
        if (view.width == 0 || view.height == 0) return
        val target = map.cameraPosition.target ?: return
        // Girado, la pantalla abarca más: cuenta el rectángulo que la contiene ya girada.
        val bearing = Math.toRadians(map.cameraPosition.bearing)
        val cos = abs(cos(bearing))
        val sin = abs(sin(bearing))
        val width = (view.width * cos + view.height * sin).toInt()
        val height = (view.width * sin + view.height * cos).toInt()
        val limits = cameraLimits(map, width, height)
        val area = MapStyleLoader.TILES_AREA
        val farAway = target.latitude !in area.south..area.north || target.longitude !in area.west..area.east
        if (farAway) {
            val centre = LatLng((area.north + area.south) / 2, (area.east + area.west) / 2)
            map.easeCamera(CameraUpdateFactory.newLatLngZoom(centre, limits.minZoom), RECENTRE_ANIMATION_MS)
            return
        }
        // Al girar con el mapa muy alejado, las esquinas se saldrían de Zaragoza: se acerca lo justo.
        if (map.cameraPosition.zoom < limits.minZoom - ZOOM_TOLERANCE) {
            val allowed = limits.targetBounds
            val centre = LatLng(
                target.latitude.coerceIn(allowed.south, allowed.north),
                target.longitude.coerceIn(allowed.west, allowed.east),
            )
            map.easeCamera(CameraUpdateFactory.newLatLngZoom(centre, limits.minZoom), BOUNCE_ANIMATION_MS)
            return
        }
        val allowed = limits.targetBounds
        val lat = target.latitude.coerceIn(allowed.south, allowed.north)
        val lon = target.longitude.coerceIn(allowed.west, allowed.east)
        if (lat == target.latitude && lon == target.longitude) return
        map.easeCamera(CameraUpdateFactory.newLatLng(LatLng(lat, lon)), BOUNCE_ANIMATION_MS)
    }

    private fun onCameraIdle(map: MapLibreMap) {
        if (destroyed) return
        if (!headingMode) snapNorth(map)
        keepInsideArea(map)
        onMapSettled()
        renderCompassMode()
    }

    private fun tunePerformance(map: MapLibreMap) {
        map.tileLodPitchThreshold = Math.toRadians(LOD_PITCH_DEGREES)
        map.tileLodScale = LOD_SCALE
        map.tileLodMinRadius = LOD_MIN_RADIUS
        map.prefetchZoomDelta = PREFETCH_ZOOM_DELTA
    }

    private var shown3d: Boolean? = null

    /**
     * Los edificios en 3D sólo con el mapa inclinado: desde arriba se ven igual
     * que los planos y cuestan mucho más de dibujar.
     */
    private fun render3d() {
        val tilt = map?.cameraPosition?.tilt ?: return
        val on = tilt > BUILDINGS_3D_TILT
        if (on == shown3d) return
        val layer = style?.getLayer(MapStyleLoader.BUILDINGS_3D_LAYER) ?: return
        shown3d = on
        layer.setProperties(PropertyFactory.visibility(if (on) Property.VISIBLE else Property.NONE))
    }

    private fun snapNorth(map: MapLibreMap) {
        val bearing = map.cameraPosition.bearing
        val offset = abs(((bearing + 180) % 360 + 360) % 360 - 180)
        if (offset > 0.0 && offset <= SNAP_NORTH_DEGREES) map.easeCamera(CameraUpdateFactory.bearingTo(0.0), BOUNCE_ANIMATION_MS)
    }


    /** Gira la aguja con el mapa (la brújula está siempre a la vista). */
    private fun renderCompass(bearing: Double) {
        controls.headingMode = headingMode
        controls.bearing = bearing.toFloat()
        controls.rotated = isRotated()
    }

    private fun renderCompassMode() = renderCompass(map?.cameraPosition?.bearing ?: 0.0)

    /**
     * Girado: la brújula lo enseña y al tocarla vuelve el norte arriba. La
     * inclinación (3D) no cuenta: es aparte, con dos dedos o con el ajuste
     * "Mapa en 3D al navegar"; la brújula nunca la toca (lo eligió el usuario).
     */
    private fun isRotated(): Boolean {
        val camera = map?.cameraPosition ?: return false
        return abs(((camera.bearing + 180) % 360 + 360) % 360 - 180) > NORTH_TOLERANCE_DEGREES
    }

    // --- Brújula del móvil ---

    private val heading by lazy { activity.appContainer.deviceHeading }

    /** Si el mapa gira con la brújula del móvil (si no, se gira a mano o va con el norte arriba). */
    private var headingMode = false
    private var deviceBearing: Float? = null
    private val mapVisible = MutableStateFlow(true)

    /** Con otra pestaña delante, el mapa no se ve: nada de brújula ni de vista. */
    fun setVisible(visible: Boolean) {
        mapVisible.value = visible
        mapView.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /**
     * Como en Organic Maps: con el mapa girado o orientado, vuelve el norte
     * arriba; con el norte arriba, el mapa pasa a girar con el móvil y a
     * seguir la posición. Sólo orienta: la inclinación se queda como esté.
     */
    private fun onCompassTapped() {
        val map = map ?: return
        if (headingMode || isRotated()) {
            val wasHeading = headingMode
            headingByNavigation = false
            setHeadingMode(false)
            map.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()), COMPASS_ANIMATION_MS)
            if (wasHeading) showHint(getString(UiR.string.map_heading_off), R.drawable.ic_compass)
            return
        }
        if (!heading.available) {
            showHint(getString(UiR.string.map_no_compass), R.drawable.ic_compass)
            return
        }
        setHeadingMode(true)
        following = true
        followedLocation = null
        if (viewModel.currentLocation == null) activity.requestLocation()
        trackCamera()
        showHint(getString(UiR.string.map_heading_on), DR.drawable.ic_navigation)
    }

    private fun setHeadingMode(on: Boolean) {
        headingMode = on
        if (!on) headingCamera?.stop()
        // Girar con dos dedos sigue activo: al empezar a girar se sale de este modo (ver tuneGestures).
        renderCompassMode()
    }


    private fun onHeading(bearing: Float?) {
        deviceBearing = bearing
        // El haz del punto propio, solo con cambios que se noten (es redibujar una capa).
        val drawn = drawnBearing
        if (bearing == null || drawn == null || abs(((bearing - drawn + 540f) % 360f) - 180f) >= BEAM_STEP_DEGREES) {
            drawnBearing = bearing
            renderUser()
        }
        if (headingMode && bearing != null) trackCamera()
    }

    private var drawnBearing: Float? = null

    private var headingCamera: HeadingCamera? = null

    /** El punto propio con su haz hacia donde mira el móvil. */
    private fun renderUser() {
        val loaded = style ?: return
        val drawn = Triple(lastState?.location, drawnBearing, onboard?.takeIf { journey?.navigating == true }?.mode)
        if (loaded !== userStyle || drawn != userDrawn) {
            userStyle = loaded
            userDrawn = drawn
            loaded.getSourceAs<GeoJsonSource>(StopMarkers.USER_SOURCE_ID)?.setGeoJson(StopMarkers.user(drawn.first, drawn.second, drawn.third))
        }
        renderLocateButton()
    }

    /** Lo último que se dibujó del punto propio: el estado llega también sin que te muevas. */
    private var userDrawn: Triple<Coordinates?, Float?, LegMode?>? = null
    private var userStyle: Style? = null

    /** El botón de ubicación dice si el mapa está en tu sitio (tu posición en el centro de la pantalla). */
    private fun renderLocateButton() {
        val mapLibreMap = map ?: return
        val location = lastState?.location
        val centred = location != null && run {
            val user = mapLibreMap.projection.toScreenLocation(LatLng(location.latitude, location.longitude))
            val target = mapLibreMap.cameraPosition.target ?: return@run false
            val centre = mapLibreMap.projection.toScreenLocation(target)
            kotlin.math.hypot((user.x - centre.x).toDouble(), (user.y - centre.y).toDouble()) <=
                LOCATE_CENTRED_DP * resources.displayMetrics.density
        }
        controls.centred = centred
    }

    /**
     * Mueve la cámara a la vez a la posición (si se sigue) y a la orientación
     * del móvil (si el mapa va orientado), en una sola animación corta: dos
     * animaciones seguidas se cortarían la una a la otra.
     */
    private fun trackCamera() {
        val map = map ?: return
        if ((gestures?.touching ?: 0) > 0) return
        val camera = map.cameraPosition
        val builder = CameraPosition.Builder(camera)
        val location = lastState?.location
        // Fuera del mapa no se sigue la posición: la cámara iría y volvería a Zaragoza sin parar.
        val followed = location?.takeIf { following && (headingMode || journey?.navigating == true) && onMap(it) }
        val follow = followed != null
        if (followed != null) {
            builder.target(LatLng(followed.latitude, followed.longitude))
            if (journey?.navigating == true && camera.zoom < NAV_ZOOM) builder.zoom(NAV_ZOOM)
        }
        if (!follow && !headingMode) return
        // Con la brújula, la cámara va en cada fotograma hacia donde mira el móvil (HeadingCamera).
        val bearing = deviceBearing.takeIf { headingMode }
        if (bearing != null) {
            var tilt: Double? = null
            if (navTiltPending && follow && journey?.navigating == true) {
                navTiltPending = false
                if (camera.tilt < NAV_TILT) {
                    tilt = NAV_TILT
                    tiltedByNavigation = true
                }
            }
            val zoom = NAV_ZOOM.takeIf { follow && journey?.navigating == true && camera.zoom < NAV_ZOOM }
            headingCamera?.update(bearing, followed?.let { LatLng(it.latitude, it.longitude) }, zoom, tilt)
            return
        }
        // Navegando, el mapa se inclina una vez (al empezar o al volver a tu ubicación); si lo pones plano, se queda plano.
        if (navTiltPending && follow && journey?.navigating == true) {
            navTiltPending = false
            if (camera.tilt < NAV_TILT) {
                builder.tilt(NAV_TILT)
                tiltedByNavigation = true
            }
        }
        map.easeCamera(CameraUpdateFactory.newCameraPosition(builder.build()), TRACK_ANIMATION_MS)
    }

    private fun cameraLimits(map: MapLibreMap, widthPx: Int, heightPx: Int): CameraLimits {
        val density = resources.displayMetrics.density.toDouble()
        return ScreenBounds.limits(MapStyleLoader.TILES_AREA, widthPx / density, heightPx / density, map.cameraPosition.zoom, MIN_ZOOM, EDGE_OVERSCROLL)
    }

    /** Centra el mapa en una parada y abre su ficha (desde lista o favoritos). */
    fun focusStop(encodedKey: String) {
        val stop = lastState?.allStops?.firstOrNull { it.key.encode() == encodedKey }
        if (map == null || style == null || stop == null) {
            pendingFocus = encodedKey
            return
        }
        pendingFocus = null
        centreOn(stop.position, 16.5)
        activity.openStop(fromMap = true, key = stop.key)
    }

    /** Postes de una línea como claves de parada: rurales o urbanos según la línea, con el otro de respaldo. */
    private fun lineStopKeys(route: LineRoute): Set<StopKey> {
        val known = lastState?.allStops.orEmpty().mapTo(HashSet()) { it.key }
        val (first, second) = if (route.rural) "rural-" to "tuzsa-" else "tuzsa-" to "rural-"
        return route.stops.mapNotNull { number ->
            listOf(first + number, second + number).map { StopKey(TransportMode.BUS, it) }.firstOrNull { it in known }
        }.toSet()
    }

    /** Recorrido de la línea en el mapa y su tarjeta (destinos, cerrar). */
    private fun renderLine(fitCamera: Boolean) {
        if (destroyed) return
        val shown = line
        val context = activity
        val color = shown?.route?.color?.takeIf { it.length == 6 }?.let { "#$it" }
            ?: StopMarkers.hex(ContextCompat.getColor(context, R.color.mode_bus))
        val route = shown?.route
        val byKey = lastState?.allStops.orEmpty().associateBy { it.key }
        val positions = route?.let { lineStopKeys(it).mapNotNull { key -> byKey[key]?.position } }.orEmpty()
        style?.let { LineLayers.render(it, route, positions, color) }
        cards.line = shown?.let {
            LineCard(
                line = it.line,
                color = Color(color.toColorInt()),
                title = getString(UiR.string.line_title, it.line),
                detail = lineDetail(it),
            )
        }
        renderJourneyCardVisibility()
        if (fitCamera) shown?.route?.let { fitShapes(it.shapes.flatten()) }
    }

    private fun lineDetail(shown: ShownLine): String {
        val context = activity
        return when {
            shown.loading -> getString(UiR.string.line_loading)
            shown.route == null -> shown.error?.let { Texts.shortError(context, it) } ?: getString(UiR.string.line_no_route)
            shown.route.headsigns.isNotEmpty() -> shown.route.headsigns.take(3).joinToString(" · ") { getString(UiR.string.line_towards, it) }
            else -> resources.getQuantityString(UiR.plurals.line_stops, shown.route.stops.size, shown.route.stops.size)
        }
    }

    /** Encuadra unos puntos, dejando sitio abajo para la tarjeta. */
    private fun fitShapes(points: List<Coordinates>) {
        val map = map ?: return
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.latitude, it.longitude)) } }.build()
        val density = resources.displayMetrics.density
        val side = (40 * density).toInt()
        val bottom = (cardsHeight.takeIf { it > 0 } ?: (110 * density).toInt()) + (24 * density).toInt()
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, side, (130 * density).toInt(), side, bottom), ROUTE_ANIMATION_MS)
    }

    /** Lleva la cámara a una ubicación guardada (desde el botón o desde ajustes). */
    fun focusPlace(place: SavedPlace) {
        if (map == null) {
            pendingPlace = place
            return
        }
        moveTo(place, animate = true)
    }

    private fun moveTo(place: SavedPlace, animate: Boolean) {
        val map = map ?: return
        pendingPlace = null
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(place.position.latitude, place.position.longitude), place.zoom)
        if (animate) map.animateCamera(update, PLACE_ANIMATION_MS) else map.moveCamera(update)
    }

    private fun render(state: StopsUiState) {
        if (destroyed) return
        when {
            manualRefresh == ManualRefresh.REQUESTED && state.refreshing -> manualRefresh = ManualRefresh.RUNNING
            manualRefresh == ManualRefresh.RUNNING && !state.refreshing -> {
                manualRefresh = ManualRefresh.NONE
                val error = state.lastError
                if (state.partialFailure) {
                    // Algo sí llegó: se explica qué falla y que lo demás va bien, sin alarmar.
                    showHint(Texts.partialExplain(activity, state.failedModes), DR.drawable.ic_warning, LONG_HINT_MS)
                } else if (error != null) {
                    showHint(Texts.shortError(activity, error), DR.drawable.ic_close)
                } else {
                    showHint(getString(UiR.string.refresh_done), DR.drawable.ic_check)
                }
            }
        }
        renderRiding(state.ridingBike)
        val time = state.lastRefreshMillis?.let { DateFormat.getTimeFormat(activity).format(Date(it)) }
        val error = state.lastError
        top.status = StatusPill(
            text = when {
                state.partialFailure -> Texts.partialShort(activity, state.failedModes)
                error != null -> Texts.shortError(activity, error)
                time != null -> time
                else -> getString(UiR.string.loading)
            },
            description = listOfNotNull(
                if (state.partialFailure) Texts.partialExplain(activity, state.failedModes) else error?.let { Texts.error(activity, it) },
                time?.let { getString(UiR.string.updated_at, it) },
                getString(UiR.string.refresh),
            ).joinToString(". "),
            refreshing = state.refreshing,
            warning = error != null || state.partialFailure,
        )

        val loaded = style ?: return
        // Con cada lectura del GPS llega un estado nuevo: si solo cambió la posición, las paradas ya están.
        val withoutLocation = state.copy(location = null)
        val samePlaces = loaded === renderedStyle && withoutLocation == renderedState && routeStops === renderedRouteStops
        renderedStyle = loaded
        renderedState = withoutLocation
        renderedRouteStops = routeStops
        if (!samePlaces) renderStops(loaded, state)
        renderUser()
        afterRender(state)
    }

    private var renderedStyle: Style? = null
    private var renderedState: StopsUiState? = null
    private var renderedRouteStops: Set<StopKey>? = null

    private fun renderStops(loaded: Style, state: StopsUiState) {
        line?.route?.let { route ->
            if (lineStops.isEmpty() && state.allStops.isNotEmpty()) {
                lineStops = lineStopKeys(route)
                routeStops = journeyStops + lineStops
                renderLine(fitCamera = false)
            }
        }
        TransportMode.entries.forEach { mode -> renderMode(loaded, mode, state) }
        // Los minutos, junto a todos los andenes que se ven: también las favoritas
        // y los de una ruta cuando el tranvía está oculto con los chips.
        TramTimesLayer.render(loaded, shownStops(TransportMode.TRAM, state), state.allStops, state.tramTimes)
    }

    private fun afterRender(state: StopsUiState) {

        if (following && (journey?.navigating == true || headingMode) && state.location != null && state.location != followedLocation) {
            followedLocation = state.location
            trackCamera()
        }
        val here = state.location
        if (centreOnNextFix && here != null) {
            centreOnNextFix = false
            if (onMap(here)) centreOn(here, LOCATE_ZOOM) else showOutsideHint()
        }
        pendingFocus?.let { if (state.allStops.isNotEmpty()) focusStop(it) }
        // Los anclajes y bicis de la tarjeta de navegación cambian con cada refresco de Bizi.
        if (journey?.navigating == true) renderNavigation()
    }

    /**
     * Paradas de [mode] que se dibujan: con una línea en pantalla, sólo sus postes; si no,
     * un modo oculto sigue enseñando favoritas y paradas de la ruta.
     */
    private fun shownStops(mode: TransportMode, state: StopsUiState): List<Stop> =
        if (line?.route != null) {
            if (mode == TransportMode.BUS) state.allStops.filter { it.key in lineStops } else emptyList()
        } else if (mode in state.visibleModes) {
            state.allStops.filter { it.mode == mode }
        } else {
            state.allStops.filter { it.mode == mode && (it.key in state.favourites || it.key in routeStops) }
        }

    /**
     * Reescribe la fuente de un modo sólo si sus paradas han cambiado, y monta
     * el GeoJSON fuera del hilo principal: con el refresco de Bizi cada minuto,
     * el bus (1 270 postes) no se vuelve a tocar.
     */
    private fun renderMode(loaded: Style, mode: TransportMode, state: StopsUiState) {
        val stops = shownStops(mode, state)
        val riding = state.ridingBike && mode == TransportMode.BIZI
        val signature = stops to riding
        if (renderedByMode[mode] == signature) return
        renderedByMode[mode] = signature
        renderJobs[mode]?.cancel()
        val context = activity.applicationContext
        renderJobs[mode] = activity.lifecycleScope.launch {
            val features = withContext(Dispatchers.Default) { StopMarkers.features(context, stops, riding) }
            if (style === loaded) loaded.getSourceAs<GeoJsonSource>(StopMarkers.sourceId(mode))?.setGeoJson(features)
        }
    }

    /**
     * Actualización pedida tocando la píldora: se avisa al terminar, pero sólo
     * después de haberla visto en marcha, para no decir "Datos actualizados"
     * con un redibujado anterior.
     */
    private enum class ManualRefresh { NONE, REQUESTED, RUNNING }

    private var manualRefresh = ManualRefresh.NONE
    private val hideHint = Runnable { top.hint = null }

    /** Aviso breve bajo los filtros (arriba, para no tapar los botones del mapa). */
    private fun showHint(text: String, @DrawableRes icon: Int, visibleMillis: Long = HINT_VISIBLE_MS) {
        val root = mapView
        root.removeCallbacks(hideHint)
        top.hint = MapHint(text, icon)
        root.postDelayed(hideHint, visibleMillis)
    }

    private fun onLocateTapped() {
        // Lejos de Zaragoza no hay mapa al que llevarte: se avisa y se puede seguir explorando.
        viewModel.currentLocation?.let { here ->
            if (!onMap(here)) {
                showOutsideHint()
                return
            }
        }
        if (journey?.navigating == true || headingMode) following = true
        followedLocation = null
        centreOnNextFix = true
        if (journey?.navigating == true) navTiltPending = viewModel.navTilt3d.value
        viewModel.currentLocation?.let { centreOn(it, LOCATE_ZOOM) }
        activity.requestLocation()
    }

    private fun onStatusTapped() {
        manualRefresh = ManualRefresh.REQUESTED
        val state = lastState
        val error = state?.lastError
        // Si algo falla, primero se explica qué (sin tecnicismos); la actualización va igual.
        when {
            state?.partialFailure == true -> showHint(Texts.partialExplain(activity, state.failedModes), DR.drawable.ic_warning, LONG_HINT_MS)
            error != null -> showHint(Texts.error(activity, error), DR.drawable.ic_warning, LONG_HINT_MS)
            else -> showHint(getString(UiR.string.refresh_started), DR.drawable.ic_refresh)
        }
        viewModel.refresh(force = true)
    }

    private fun toggleRiding() {
        val riding = !(lastState?.ridingBike ?: false)
        viewModel.setRidingBike(riding)
        showHint(
            getString(if (riding) UiR.string.riding_on_snackbar else UiR.string.riding_off_snackbar),
            if (riding) DR.drawable.ic_parking else DR.drawable.ic_place_pedal_bike,
        )
    }

    private fun renderRiding(riding: Boolean) {
        controls.riding = riding
    }

    /**
     * Con el diagnóstico activado, qué no funciona dicho para cualquiera:
     * "Tranvía sin datos · lo demás va bien". Una fuente de respaldo caída
     * con la principal bien no cuenta (ver FeatureSummary).
     */
    private fun renderConnection(summary: FeatureSummary?) {
        val down = summary?.down.orEmpty()
        if (summary == null || down.isEmpty()) {
            top.connection = null
            return
        }
        val context = activity
        val names = down.map { Texts.featureName(context, it) }
        top.connection = when {
            summary.looksLikeOwnConnection -> getString(UiR.string.health_pill_offline)
            summary.working.isEmpty() -> getString(UiR.string.health_pill_all)
            down.size == 1 -> getString(UiR.string.health_pill_one, Texts.capitalised(names[0]))
            else -> getString(UiR.string.health_pill_many, Texts.joinNames(context, names))
        }
    }


    private fun renderPlaces() {
        // En la pantalla de bloqueo no se enseñan (casa, trabajo…: cualquiera podría verlas).
        style?.getSourceAs<GeoJsonSource>(StopMarkers.PLACES_SOURCE_ID)?.setGeoJson(StopMarkers.places(if (locked) emptyList() else places))
    }

    private fun renderPicked() {
        val point = picked
        style?.getSourceAs<GeoJsonSource>(StopMarkers.PICKED_SOURCE_ID)?.setGeoJson(StopMarkers.point(point?.position))
        val details = viewModel.pickedDetails.value
        cards.picked = point?.let {
            PickedCard(
                name = it.name,
                detail = it.detail,
                extra = details?.let { d -> PlaceInfoSheet.summary(activity, d) }.orEmpty(),
                canSave = it.savedId == null,
            )
        }
        renderJourneyCardVisibility()
    }

    private fun renderJourney(fitCamera: Boolean) {
        val shown = journey
        renderRouteCard()
        renderJourneyCardVisibility()
        if (shown != null && fitCamera) {
            cards.stepsOpen = false
            fitJourney(shown)
        }
    }

    /**
     * La ruta elegida no desaparece al buscar un sitio o ver una línea: su
     * tarjeta se aparta mientras tanto y vuelve al cerrarlos. Con una línea en
     * pantalla tampoco se dibuja (se mezclarían los dos trazados).
     */
    private fun renderJourneyCardVisibility() {
        if (destroyed) return
        renderRoute()
        mapView.post { updateMapPadding() }
    }

    /** La ruta en el mapa; navegando, con lo ya recorrido apagado y la próxima parada marcada. */
    private fun renderRoute() {
        val loaded = style ?: return
        val shown = journey
        RouteLayers.render(loaded, activity, shown?.journey?.takeIf { line == null }, progress?.takeIf { shown?.navigating == true })
    }

    private var appliedBottomPadding = 0

    /**
     * El mapa sabe cuánto tapa la tarjeta de la ruta: el centro (donde se
     * sigue tu posición) queda en la parte visible. Sin esto, al abrir los
     * pasos la tarjeta crecía y tapaba el punto de tu ubicación.
     */
    private fun updateMapPadding() {
        if (destroyed) return
        val map = map ?: return
        // Por el estado, no por la vista: al ocultarse la tarjeta sigue "visible" mientras se anima.
        val cardShown = cards.routeShown
        val covered = if (cardShown && cardsHeight > 0) {
            val mapTop = IntArray(2).also { mapView.getLocationInWindow(it) }[1]
            val cardTop = cardsTop
            (mapView.height - (cardTop - mapTop)).coerceIn(0, mapView.height / 2)
        } else {
            0
        }
        if (covered == appliedBottomPadding) return
        appliedBottomPadding = covered
        map.moveCamera(CameraUpdateFactory.paddingTo(0.0, 0.0, 0.0, covered.toDouble()))
        if (following) {
            followedLocation = null
            trackCamera()
        }
    }

    /** Seguir la posición con la cámara mientras se navega (hasta que se mueve el mapa con el dedo). */
    private var following = false
    private var followedLocation: Coordinates? = null
    private var progress: NavProgress? = null
    private var onboard: Onboard? = null
    private var departures: LiveDepartures? = null

    /** La brújula la encendió la navegación (y la apaga al terminar); si ya estaba puesta, se respeta. */
    private var headingByNavigation = false

    /**
     * Al empezar a navegar (también al volver a la app navegando), el mapa
     * gira con la brújula y te sigue, como en cualquier navegador; al terminar
     * vuelve el norte arriba.
     */
    /** Inclinar el mapa la próxima vez que la cámara siga tu posición navegando. */
    private var navTiltPending = false

    /** Acceso al motor para pasar de 60° (null: se queda en 60°). */
    /** Gestos propios (inclinar, y si hay dedos en el mapa); ver MapGestures. */
    private var gestures: MapGestures? = null

    /** La inclinación actual la puso la navegación (ajuste "Mapa en 3D al navegar"), no un gesto. */
    private var tiltedByNavigation = false

    private fun onNavigatingChanged(was: Boolean, now: Boolean) {
        if (was == now) return
        if (now) {
            following = true
            followedLocation = null
            // Inclinado sólo si se eligió en ajustes ("Mapa en 3D al navegar").
            navTiltPending = viewModel.navTilt3d.value
            if (!headingMode && heading.available) {
                headingByNavigation = true
                setHeadingMode(true)
            }
            trackCamera()
        } else {
            navTiltPending = false
            following = false
            val map = map ?: return
            // Al terminar, plano sólo si lo inclinó la navegación (ajuste 3D); si lo inclinaste tú, se queda.
            val flat = CameraPosition.Builder(map.cameraPosition)
            if (tiltedByNavigation) flat.tilt(0.0)
            tiltedByNavigation = false
            if (headingByNavigation) {
                headingByNavigation = false
                setHeadingMode(false)
                flat.bearing(0.0)
            }
            map.animateCamera(CameraUpdateFactory.newCameraPosition(flat.build()), COMPASS_ANIMATION_MS)
        }
    }

    private fun startNavigation() {
        if (journey == null) return
        if (!activity.appContainer.deviceLocation.hasPermission()) {
            showHint(getString(UiR.string.nav_need_location), DR.drawable.ic_my_location)
            activity.requestLocation()
        }
        activity.requestNotifications()
        viewModel.startNavigation()
        activity.lifecycleScope.launch {
            if (viewModel.consumeNavIntro()) showHint(getString(UiR.string.nav_intro), DR.drawable.ic_navigation, LONG_HINT_MS)
        }
        following = true
        followedLocation = null
        viewModel.currentLocation?.takeIf { onMap(it) }?.let { centreOn(it, NAV_ZOOM) }
    }

    /** Navegando: qué toca ahora, con las paradas que faltan si se va en bus o tranvía. */
    private fun renderNavigation() = renderRouteCard()

    /**
     * La tarjeta de la ruta; navegando, con lo que toca ahora (el mismo texto que la
     * notificación) y, en bus o tranvía, las paradas que faltan.
     */
    private fun renderRouteCard() {
        val shown = journey
        if (shown == null) {
            cards.route = null
            return
        }
        val context = activity
        val bizi = biziByNumber(lastState?.allStops.orEmpty())
        val now = progress
        val extras = NavExtras(onboard, departures, viewModel.biziPass.value, System.currentTimeMillis())
        val nav = if (shown.navigating && now != null) {
            NavTexts.describe(context, shown, now, bizi, extras)?.let { text ->
                NavCard(
                    arrival = NavTexts.arrival(context, text),
                    remaining = NavTexts.remaining(context, text, extras.nowMillis),
                    mode = text.mode,
                    instruction = text.instruction,
                    detail = text.details.joinToString(" · "),
                    biziSince = onboard?.takeIf { it.mode == LegMode.BIZI }?.sinceMillis,
                    biziCost = text.biziCost,
                    board = boardButton(),
                    stops = Timeline.of(context, shown.journey.legs.getOrNull(now.legIndex), now),
                )
            }
        } else {
            null
        }
        cards.route = RouteCard(shown.journey, bizi, shown.destination, shown.navigating, locked, nav)
    }

    private fun boardButton(): BoardButton? = when (val action = boardAction()) {
        null -> null
        BoardAction.LeaveBike -> BoardButton(getString(UiR.string.nav_leave_bike), DR.drawable.ic_parking)
        is BoardAction.Board -> BoardButton(
            getString(
                when (action.mode) {
                    LegMode.BIZI -> UiR.string.nav_board_bike
                    LegMode.TRAM -> UiR.string.nav_board_tram
                    else -> UiR.string.nav_board_bus
                },
            ),
            JourneyViews.icon(action.mode),
        )
    }

    /** El botón principal navegando: subir a un vehículo (tramo [legIndex]) o dejar la bici. */
    private sealed interface BoardAction {
        data class Board(val legIndex: Int, val mode: LegMode) : BoardAction
        data object LeaveBike : BoardAction
    }

    /** Qué ofrece el botón de la tarjeta: subir al vehículo que toca o, con la bici cogida, dejarla. */
    private fun boardAction(): BoardAction? {
        val shown = journey?.takeIf { it.navigating } ?: return null
        val target = viewModel.navBoardTarget()
        if (target != null) return BoardAction.Board(target, shown.journey.legs[target].mode)
        return BoardAction.LeaveBike.takeIf { onboard?.mode == LegMode.BIZI }
    }

    private fun onBoardTapped() {
        mapView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (boardAction()) {
            null -> Unit
            BoardAction.LeaveBike -> viewModel.navLeaveBike()
            is BoardAction.Board -> viewModel.navBoard()
        }
    }

    // --- Pantalla de bloqueo ---

    /** La app se ve sobre la pantalla de bloqueo (navegando): sólo la ruta, sin buscador, sitios guardados ni pestañas. */
    private var locked = false

    private fun renderLocked(value: Boolean) {
        if (destroyed) return
        locked = value
        placesControl?.hidden = value
        placesControl?.render()
        renderNavigation()
        top.hidden = value || (viewModel.navHideTabs.value && journey?.navigating == true)
        if (value) viewModel.pickPlace(null)
        renderPlaces()
    }

    /** Hace [action] ya o, en la pantalla de bloqueo, después de desbloquear. */
    private fun whenUnlocked(action: () -> Unit) {
        if (!locked) {
            action()
            return
        }
        showHint(getString(UiR.string.nav_lock_unlock), DR.drawable.ic_lock)
        activity.requestUnlock(action)
    }

    private fun onNavEvent(event: NavEvent) {
        when (event) {
            NavEvent.Arrived -> {
                following = false
                showHint(getString(UiR.string.nav_arrived), DR.drawable.ic_check)
            }
            NavEvent.BikeTaken -> showHint(getString(UiR.string.nav_bike_taken), DR.drawable.ic_parking, LONG_HINT_MS)
            is NavEvent.BikeLeft -> showHint(
                if (event.cents > 0) getString(UiR.string.nav_bike_left, event.minutes, BiziFare.format(event.cents)) else getString(UiR.string.nav_bike_left_free, event.minutes),
                DR.drawable.ic_check,
                LONG_HINT_MS,
            )
            is NavEvent.Boarded -> showHint(getString(UiR.string.nav_boarded), JourneyViews.icon(event.mode))
            is NavEvent.BiziWarning -> NavTexts.biziWarning(activity, event.warning).let { (title, text) ->
                showHint("$title. $text", DR.drawable.ic_warning, LONG_HINT_MS)
            }
            is NavEvent.GetOffNext -> showHint(getString(UiR.string.nav_get_off_next, event.stop), DR.drawable.ic_warning, LONG_HINT_MS)
            NavEvent.OffRoute -> showHint(getString(UiR.string.nav_off_route_hint), DR.drawable.ic_warning)
            is NavEvent.Redirected -> showHint(getString(UiR.string.nav_redirected, event.previous, event.station, resources.getQuantityString(UiR.plurals.nav_free_docks, event.docks, event.docks)), DR.drawable.ic_parking, LONG_HINT_MS)
            is NavEvent.PickupChanged -> NavTexts.dockAlert(activity, event).let { (title, text) ->
                showHint("$title. $text", DR.drawable.ic_bike, LONG_HINT_MS)
            }
            is NavEvent.LowBikes -> NavTexts.dockAlert(activity, event).let { (title, text) ->
                showHint("$title. $text", DR.drawable.ic_warning, LONG_HINT_MS)
            }
            is NavEvent.LowDocks -> NavTexts.dockAlert(activity, event).let { (title, text) ->
                showHint("$title. $text", DR.drawable.ic_warning, LONG_HINT_MS)
            }
        }
    }

    /** Abre o cierra los tramos de la ruta, con la tarjeta creciendo hacia arriba. */

    private fun fitJourney(shown: ShownJourney) {
        val map = map ?: return
        val points = shown.journey.legs.flatMap { leg -> leg.shape.ifEmpty { listOf(leg.from.position, leg.to.position) } }
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.latitude, it.longitude)) } }.build()
        val density = resources.displayMetrics.density
        val side = (48 * density).toInt()
        val top = (150 * density).toInt()
        // La tarjeta de la ruta ocupa la parte de abajo: se deja sitio para que no tape el destino.
        val bottom = (cardsHeight.takeIf { it > 0 } ?: (140 * density).toInt()) + (32 * density).toInt()
        // El mapa ya descuenta lo que tapa la tarjeta (updateMapPadding): no se cuenta dos veces.
        val extra = (bottom - appliedBottomPadding).coerceAtLeast((32 * density).toInt())
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, side, top, side, extra), ROUTE_ANIMATION_MS)
    }


    /** Guarda lo que se ve en el centro del mapa, con el zoom de ahora. */
    private fun saveCurrentView() {
        val camera = map?.cameraPosition ?: return
        val target = camera.target ?: return
        PlaceDialogs.saveNew(activity, viewModel, Coordinates(target.latitude, target.longitude), "", "", camera.zoom, ::onPlaceSaved)
    }

    private fun savePicked(point: PlacePoint) {
        val position = point.position ?: return
        PlaceDialogs.saveNew(activity, viewModel, position, point.name, PlacePoint.addressOf(point, getString(UiR.string.map_point))) {
            viewModel.pickPlace(null)
            onPlaceSaved(it)
        }
    }

    private fun onPlaceSaved(name: String) = showHint(getString(UiR.string.place_saved, name), DR.drawable.ic_bookmark)

    private fun onMapTapped(map: MapLibreMap, point: LatLng): Boolean {
        val screen = map.projection.toScreenLocation(point)
        val slop = TOUCH_SLOP_DP * resources.displayMetrics.density
        val area = RectF(screen.x - slop, screen.y - slop, screen.x + slop, screen.y + slop)
        // Primero las ubicaciones guardadas: van dibujadas encima de las paradas.
        map.queryRenderedFeatures(area, *StopMarkers.placeLayers)
            .firstNotNullOfOrNull { it.getStringProperty(StopMarkers.PROP_PLACE_ID) }
            ?.let { id -> places.firstOrNull { it.id == id } }
            ?.let { place ->
                viewModel.pickPlace(PlacePoint(place.name, place.address.ifEmpty { getString(UiR.string.search_saved) }, place.position, savedId = place.id))
                return true
            }
        val features = map.queryRenderedFeatures(area, *StopMarkers.touchableLayers)
        val key = features.firstNotNullOfOrNull { it.getStringProperty(StopMarkers.PROP_KEY) }?.let { StopKey.decode(it) }
        if (key != null) {
            activity.openStop(fromMap = true, key = key)
            return true
        }
        // Lo último, un comercio o sitio de OSM: se marca como un sitio buscado, con sus datos.
        val poi = map.queryRenderedFeatures(area, *PoiLayer.touchable).firstOrNull() ?: return false
        val position = (poi.geometry() as? Point) ?: return false
        val category = PoiCategory.label(poi.getStringProperty(PoiLayer.PROP_KEY).orEmpty(), poi.getStringProperty(PoiLayer.PROP_VALUE).orEmpty())
        val address = poi.getStringProperty(PoiLayer.PROP_ADDRESS).orEmpty()
        viewModel.pickPlace(
            PlacePoint(
                name = poi.getStringProperty(PoiLayer.PROP_NAME).orEmpty(),
                detail = listOf(category, address).filter { it.isNotEmpty() }.joinToString(" · "),
                position = Coordinates(position.latitude(), position.longitude()),
                osmRef = poi.getStringProperty(PoiLayer.PROP_REF),
            ),
        )
        return true
    }

    /** Al parar el mapa: el ViewModel decide si toca pedir comercios (zoom de calle). */
    private fun onMapSettled() {
        val camera = map?.cameraPosition ?: return
        val target = camera.target ?: return
        viewModel.onMapSettled(Coordinates(target.latitude, target.longitude), camera.zoom)
    }

    /** Horario, teléfono… del sitio marcado, en una línea discreta bajo su dirección. */
    private fun renderPickedDetails(details: PoiDetails?) {
        val card = cards.picked ?: return
        cards.picked = card.copy(extra = details?.let { PlaceInfoSheet.summary(activity, it) }.orEmpty())
    }

    private fun centreOn(position: Coordinates, zoom: Double) {
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(position.latitude, position.longitude), zoom), PLACE_ANIMATION_MS)
    }

    /** Si la posición cae dentro del mapa (fuera no hay teselas ni paradas). */
    private fun onMap(position: Coordinates): Boolean = position in MapStyleLoader.TILES_AREA

    private fun showOutsideHint() = showHint(getString(UiR.string.locate_outside), DR.drawable.ic_my_location)

    override fun onStart(owner: LifecycleOwner) = mapView.onStart()

    override fun onResume(owner: LifecycleOwner) = mapView.onResume()

    override fun onPause(owner: LifecycleOwner) = mapView.onPause()

    override fun onStop(owner: LifecycleOwner) {
        map?.cameraPosition?.let { camera ->
            camera.target?.let { viewModel.saveFraming(MapFraming(Coordinates(it.latitude, it.longitude), camera.zoom)) }
        }
        mapView.onStop()
    }

    fun onSaveInstanceState(outState: Bundle) = mapView.onSaveInstanceState(outState)

    fun onLowMemory() = mapView.onLowMemory()

    override fun onDestroy(owner: LifecycleOwner) {
        destroyed = true
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderJobs.values.forEach { it.cancel() }
        renderJobs.clear()
        placesControl = null
        headingCamera?.stop()
        headingCamera = null
        mapView.onDestroy()
        map = null
        gestures = null
        style = null
        renderedByMode.clear()
    }

    // Al final: las propiedades de arriba ya tienen su valor.
    init {
        setUp(savedState)
    }

    private companion object {
        /** Suelo del zoom mínimo; el real es el que hace que Zaragoza llene la pantalla (ver ScreenBounds). */
        const val MIN_ZOOM = 10.5

        /** Fracción de la pantalla que puede quedar fuera de Zaragoza, para explorar las esquinas. */
        const val EDGE_OVERSCROLL = 0.3
        const val PLACE_ANIMATION_MS = 450

        /** A cuántos dp del centro de la pantalla se considera que el mapa está "en tu sitio". */
        const val LOCATE_CENTRED_DP = 32
        const val COMPASS_ANIMATION_MS = 350

        /** Por debajo de esto se da por mirando al norte (un giro mínimo al pellizcar no cuenta). */
        const val NORTH_TOLERANCE_DEGREES = 1.0
        const val SNAP_NORTH_DEGREES = 4.0
        const val ZOOM_TOLERANCE = 0.01
        const val BOUNCE_ANIMATION_MS = 250
        const val HINT_FADE_MS = 220L
        const val HINT_VISIBLE_MS = 2500L
        const val LONG_HINT_MS = 7000L
        const val RECENTRE_ANIMATION_MS = 500
        const val ROUTE_ANIMATION_MS = 600
        const val TOUCH_SLOP_DP = 14f
        const val NAV_ZOOM = 17.2

        /** Al ir a tu ubicación con el botón (o al primer GPS). */
        const val LOCATE_ZOOM = 16.8

        /**
         * Inclinación del mapa navegando (grados; la máxima a mano, en MapGestures).
         */
        const val NAV_TILT = 50.0

        /** Giro del móvil a partir del cual se redibuja el haz del punto propio. */
        const val BEAM_STEP_DEGREES = 1.5f

        /**
         * Rendimiento: 3D a partir de 8° de inclinación; menos detalle lejano desde 30°; precarga 2 niveles.
         * Detalle por distancia (en teselas del zoom del mapa; MapLibre: radio 3, escala 1): teselas de un
         * nivel menos a partir de 1, de dos menos a partir de 2, de tres a partir de 4... Antes (radio 3,
         * escala 1.5) era 2, 3.3, 6: a 70° se cargaba el doble de lejos con todo el detalle. Las paradas y
         * los edificios solo vienen en teselas de zoom alto, así que también se quedan cerca.
         */
        const val BUILDINGS_3D_TILT = 8.0
        const val LOD_PITCH_DEGREES = 30.0
        const val LOD_SCALE = 2.0
        const val LOD_MIN_RADIUS = 2.0
        const val PREFETCH_ZOOM_DELTA = 2

        const val TRACK_ANIMATION_MS = 300
        const val CARD_TICK_MS = 15_000L
    }
}

/** Un pulso cada [millis] (el primero al momento). */
private fun tickerFlow(millis: Long) = flow {
    while (true) {
        emit(Unit)
        delay(millis)
    }
}
