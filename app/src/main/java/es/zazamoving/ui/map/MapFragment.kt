package es.zazamoving.ui.map

import android.content.res.ColorStateList
import android.graphics.RectF
import android.os.Bundle
import android.text.format.DateFormat
import android.transition.AutoTransition
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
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
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.transport.biziByNumber
import es.zazamoving.data.MapFraming
import es.zazamoving.data.network.ConnectionLog
import es.zazamoving.databinding.FragmentMapBinding
import es.zazamoving.navigation.NavEvent
import es.zazamoving.navigation.NavExtras
import es.zazamoving.navigation.NavTexts
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.ShownJourney
import es.zazamoving.ui.ShownLine
import es.zazamoving.ui.StopsUiState
import es.zazamoving.ui.common.ModeChips
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.capHeight
import es.zazamoving.ui.common.isNightMode
import es.zazamoving.ui.common.showAnimated
import es.zazamoving.ui.connection.ConnectionSheetFragment
import es.zazamoving.ui.detail.StopSheetFragment
import es.zazamoving.ui.journey.JourneyViews
import es.zazamoving.ui.places.PlaceDialogs
import es.zazamoving.ui.places.PlaceInfoSheet
import es.zazamoving.ui.places.PlacePoint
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
import org.maplibre.android.constants.MapLibreConstants
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import com.google.android.material.R as MR

@OptIn(ExperimentalCoroutinesApi::class)
class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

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

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.mapView.onCreate(savedInstanceState)
        binding.mapView.getMapAsync { mapLibreMap ->
            map = mapLibreMap
            // Se gira con dos dedos; la brújula propia (abajo) devuelve el norte arriba.
            mapLibreMap.uiSettings.isRotateGesturesEnabled = true
            mapLibreMap.uiSettings.isCompassEnabled = false
            // Inclinar con dos dedos (arriba/abajo) enseña los edificios en 3D; la brújula lo deja plano.
            mapLibreMap.uiSettings.isTiltGesturesEnabled = true
            // MapLibre recorta a 60° en Java; el motor admite más (ver PitchUnlock).
            pitchUnlock = PitchUnlock.of(mapLibreMap)
            pitchUnlock?.let { runCatching { it.setMax(MAX_TILT) }.onFailure { pitchUnlock = null } }
            if (pitchUnlock == null) mapLibreMap.setMaxPitchPreference(MapLibreConstants.MAXIMUM_TILT)
            tuneGestures(mapLibreMap)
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
            binding.mapView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> map?.let { applyMinZoom(it) } }
            mapLibreMap.addOnCameraIdleListener {
                if (!headingMode) snapNorth(mapLibreMap)
                keepInsideArea(mapLibreMap)
                onMapSettled()
                renderCompassMode()
            }
            val framing = (requireActivity().application as ZazaMovingApplication).startup.framing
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
                binding.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                viewModel.pickMapPoint(Coordinates(point.latitude, point.longitude), getString(R.string.map_point))
                true
            }
        }

        val chips = ModeChips(binding.modeChips) { mode, visible -> viewModel.setModeVisible(mode, visible) }
        binding.locate.setOnClickListener {
            // Lejos de Zaragoza no hay mapa al que llevarte: se avisa y se puede seguir explorando.
            viewModel.currentLocation?.let { here ->
                if (!onMap(here)) {
                    showOutsideHint()
                    return@setOnClickListener
                }
            }
            if (journey?.navigating == true || headingMode) following = true
            followedLocation = null
            centreOnNextFix = true
            if (journey?.navigating == true) navTiltPending = viewModel.navTilt3d.value
            viewModel.currentLocation?.let { centreOn(it, LOCATE_ZOOM) }
            (activity as? MainActivity)?.requestLocation()
        }
        compassButton = CompassButton(binding.compass)
        binding.compass.setOnClickListener { onCompassTapped() }
        binding.statusPill.setOnClickListener {
            manualRefresh = ManualRefresh.REQUESTED
            val state = lastState
            // Si algo falla, primero se explica qué (sin tecnicismos); la actualización va igual.
            when {
                state?.partialFailure == true -> showHint(Texts.partialExplain(requireContext(), state.failedModes), R.drawable.ic_warning, LONG_HINT_MS)
                state?.lastError != null -> showHint(Texts.error(requireContext(), state.lastError), R.drawable.ic_warning, LONG_HINT_MS)
                else -> showHint(getString(R.string.refresh_started), R.drawable.ic_refresh)
            }
            viewModel.refresh(force = true)
        }
        val placesControl = PlacesControl(binding, viewModel, ::focusPlace, { text, icon -> showHint(text, icon) }, ::saveCurrentView)
        this.placesControl = placesControl
        binding.places.setOnClickListener { placesControl.onButtonTapped() }
        binding.ridingSwitch.setOnClickListener { toggleRiding() }
        binding.connectionPill.setOnClickListener { ConnectionSheetFragment.show(childFragmentManager) }
        binding.ridingSwitch.clipToOutline = true
        binding.statusPill.clipToOutline = true
        binding.mapToolbar.clipToOutline = true
        binding.searchBar.setOnClickListener {
            (activity as? MainActivity)?.openPlaceSearch(REQUEST_SEARCH, getString(R.string.search_place_hint), allowMyLocation = false)
        }
        binding.searchDirections.setOnClickListener { (activity as? MainActivity)?.openJourney(to = null) }

        binding.pickedClose.setOnClickListener { viewModel.pickPlace(null) }
        binding.pickedDirections.setOnClickListener { picked?.let { (activity as? MainActivity)?.openJourney(to = it) } }
        binding.pickedSave.setOnClickListener { picked?.let { savePicked(it) } }
        binding.pickedMore.setOnClickListener {
            picked?.let { PlaceInfoSheet.show(requireContext(), it, getString(R.string.map_point), viewModel.pickedDetails.value) }
        }

        binding.journeyClose.setOnClickListener { whenUnlocked { viewModel.clearJourney() } }
        binding.journeyNavigate.setOnClickListener { if (journey?.navigating != true) startNavigation() }
        // Terminar siempre pregunta (o, sobre la pantalla de bloqueo, pide desbloquear).
        binding.journeyEnd.setOnClickListener { (activity as? MainActivity)?.confirmEndNavigation() }
        binding.navBoard.setOnClickListener { onBoardTapped() }
        // Lo que tapa la tarjeta de la ruta (más con los pasos abiertos) no cuenta como mapa visible.
        binding.journeyCard.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMapPadding() }
        binding.lineClose.setOnClickListener { viewModel.clearLine() }
        binding.journeySteps.setOnClickListener { toggleLegs() }
        binding.journeyHeader.setOnClickListener { toggleLegs() }

        parentFragmentManager.setFragmentResultListener(REQUEST_SEARCH, viewLifecycleOwner) { _, result ->
            val point = PlacePoint.fromBundle(result)
            viewModel.pickPlace(point)
            point.position?.let { centreOn(it, 16.5) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.state.collect { state ->
                        chips.render(state.visibleModes)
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
                            if (locked) return@collect
                            _binding?.searchBar?.showAnimated(!hidden)
                            // Los filtros (y la píldora de estado) también: navegando no se cambia qué se ve.
                            _binding?.filtersRow?.showAnimated(!hidden)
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
                    (activity as? MainActivity)?.lockScreen?.collect { renderLocked(it) }
                }
                launch {
                    viewModel.shownJourney.collect {
                        // Se encuadra al elegir otra ruta; no al empezar a navegar ni al cambiar de estación Bizi por el camino.
                        val isNew = it != null && it.journey != journey?.journey && !it.navigating
                        onNavigatingChanged(journey?.navigating == true, it?.navigating == true)
                        journey = it
                        val window = requireActivity().window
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

    /**
     * El mapa base va dentro de la app (ver MapStyleLoader): se prepara fuera
     * del hilo principal porque la primera vez copia las teselas. El tema se
     * elige en ajustes; al cambiarlo se recrea la actividad y se vuelve a pasar por aquí.
     */
    private fun loadStyle(mapLibreMap: MapLibreMap) {
        val night = requireContext().isNightMode
        val themed = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) { MapStyleLoader.load(themed) }
            applyStyle(mapLibreMap, Style.Builder().fromJson(json), night)
        }
    }

    private fun applyStyle(mapLibreMap: MapLibreMap, builder: Style.Builder, night: Boolean) {
        mapLibreMap.setStyle(builder) { loaded ->
            val context = context ?: return@setStyle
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
        val view = _binding?.mapView ?: return
        if (view.width == 0 || view.height == 0) return
        map.setMinZoomPreference(cameraLimits(map, view.width, view.height).minZoom)
    }

    /**
     * Al acabar un movimiento, devuelve la vista dentro de Zaragoza. Se corrige al
     * final porque cambiar el límite a mitad de una animación la corta.
     */
    private fun keepInsideArea(map: MapLibreMap) {
        val view = _binding?.mapView ?: return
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

    /** Un giro de pocos grados casi siempre es sin querer (al pellizcar): se endereza. */
    /**
     * Gestos como en CoMaps o Google Maps: girar y hacer zoom a la vez, giro que empieza
     * antes e inclinar sólo con un arrastre vertical claro. Girar quita la brújula.
     */
    private fun tuneGestures(map: MapLibreMap) {
        val density = resources.displayMetrics.density
        map.uiSettings.isDisableRotateWhenScaling = false
        // Obsoleta en MapLibre, pero sigue siendo la única forma de que no suba el umbral de giro a 25° al pellizcar.
        @Suppress("DEPRECATION")
        map.uiSettings.isIncreaseRotateThresholdWhenScaling = false
        map.uiSettings.isRotateVelocityAnimationEnabled = true
        map.gesturesManager.rotateGestureDetector.angleThreshold = ROTATE_THRESHOLD_DEGREES
        map.gesturesManager.shoveGestureDetector.apply {
            pixelDeltaThreshold = TILT_THRESHOLD_DP * density
            maxShoveAngle = TILT_MAX_ANGLE_DEGREES
        }
        // El gesto de MapLibre se para en 60°: después de él, se aplica la inclinación
        // de verdad (misma sensibilidad: 0,1° por píxel) hasta MAX_TILT.
        map.addOnShoveListener(object : MapLibreMap.OnShoveListener {
            private var startTilt = 0.0

            override fun onShoveBegin(detector: org.maplibre.android.gestures.ShoveGestureDetector) {
                startTilt = map.cameraPosition.tilt
            }

            override fun onShove(detector: org.maplibre.android.gestures.ShoveGestureDetector) {
                val unlock = pitchUnlock ?: return
                val tilt = (startTilt - SHOVE_DEGREES_PER_PIXEL * detector.deltaPixelsSinceStart).coerceIn(0.0, MAX_TILT)
                if (runCatching { unlock.setPitch(tilt) }.isFailure) pitchUnlock = null
            }

            override fun onShoveEnd(detector: org.maplibre.android.gestures.ShoveGestureDetector) = Unit
        })
        map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
            override fun onRotateBegin(detector: org.maplibre.android.gestures.RotateGestureDetector) {
                if (!headingMode) return
                headingByNavigation = false
                setHeadingMode(false)
                showHint(getString(R.string.map_heading_off), R.drawable.ic_compass)
            }

            override fun onRotate(detector: org.maplibre.android.gestures.RotateGestureDetector) = Unit

            override fun onRotateEnd(detector: org.maplibre.android.gestures.RotateGestureDetector) = Unit
        })
    }

    /**
     * Inclinado, el mapa ve hasta el horizonte: lejos, teselas de menos
     * detalle (lo mismo hacen los navegadores). Y menos teselas precargadas
     * de otros niveles de zoom (son locales: llegan rápido igual).
     */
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

    private var compassButton: CompassButton? = null

    /** Gira la aguja con el mapa (la brújula está siempre a la vista). */
    private fun renderCompass(bearing: Double) {
        compassButton?.render(headingMode, bearing, isRotated())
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

    private val heading by lazy { requireContext().appContainer.deviceHeading }

    /** Si el mapa gira con la brújula del móvil (si no, se gira a mano o va con el norte arriba). */
    private var headingMode = false
    private var deviceBearing: Float? = null
    private val mapVisible = MutableStateFlow(true)

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        mapVisible.value = !hidden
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
            if (wasHeading) showHint(getString(R.string.map_heading_off), R.drawable.ic_compass)
            return
        }
        if (!heading.available) {
            showHint(getString(R.string.map_no_compass), R.drawable.ic_compass)
            return
        }
        setHeadingMode(true)
        following = true
        followedLocation = null
        if (viewModel.currentLocation == null) (activity as? MainActivity)?.requestLocation()
        trackCamera()
        showHint(getString(R.string.map_heading_on), R.drawable.ic_navigation)
    }

    private fun setHeadingMode(on: Boolean) {
        headingMode = on
        // Girar con dos dedos sigue activo: al empezar a girar se sale de este modo (ver tuneGestures).
        renderCompassMode()
    }

    private var lastHeadingCameraMillis = 0L

    private fun onHeading(bearing: Float?) {
        deviceBearing = bearing
        renderUser()
        // Como mucho una animación de cámara por cada una que dura: si no, se encadenan y el 3D va a tirones.
        val now = android.os.SystemClock.uptimeMillis()
        if (headingMode && bearing != null && now - lastHeadingCameraMillis >= TRACK_ANIMATION_MS) {
            lastHeadingCameraMillis = now
            trackCamera()
        }
    }

    /** El punto propio con su haz hacia donde mira el móvil. */
    private fun renderUser() {
        style?.getSourceAs<GeoJsonSource>(StopMarkers.USER_SOURCE_ID)
            ?.setGeoJson(StopMarkers.user(lastState?.location, deviceBearing, onboard?.takeIf { journey?.navigating == true }?.mode))
        renderLocateButton()
    }

    private var locateCentred: Boolean? = null

    /**
     * El botón de ubicación dice si el mapa está en tu sitio: punto relleno del
     * color del tema si tu posición está en el centro de la pantalla; sólo el
     * círculo, en gris, si la cámara está en otra parte (o no hay ubicación).
     */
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
        if (centred == locateCentred) return
        val animate = locateCentred != null
        locateCentred = centred
        val button = binding.locate
        button.setImageResource(if (centred) R.drawable.ic_my_location else R.drawable.ic_location_searching)
        // El icono dice si estás centrado (punto lleno) o no (mira vacía); el color es siempre el del botón.
        button.imageTintList = android.content.res.ColorStateList.valueOf(
            MaterialColors.getColor(button, com.google.android.material.R.attr.colorOnPrimaryContainer),
        )
        androidx.core.view.ViewCompat.setStateDescription(button, getString(if (centred) R.string.locate_state_here else R.string.locate_state_away))
        if (animate) {
            button.animate().cancel()
            button.scaleX = 0.85f
            button.scaleY = 0.85f
            button.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }
    }

    /**
     * Mueve la cámara a la vez a la posición (si se sigue) y a la orientación
     * del móvil (si el mapa va orientado), en una sola animación corta: dos
     * animaciones seguidas se cortarían la una a la otra.
     */
    private fun trackCamera() {
        val map = map ?: return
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
        if (headingMode) deviceBearing?.let { builder.bearing(it.toDouble()) }
        if (!follow && !headingMode) return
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
        StopSheetFragment.show(childFragmentManager, stop.key)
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
        val binding = _binding ?: return
        val shown = line
        val context = requireContext()
        val color = shown?.route?.color?.takeIf { it.length == 6 }?.let { "#$it" }
            ?: StopMarkers.hex(ContextCompat.getColor(context, R.color.mode_bus))
        val route = shown?.route
        val byKey = lastState?.allStops.orEmpty().associateBy { it.key }
        val positions = route?.let { lineStopKeys(it).mapNotNull { key -> byKey[key]?.position } }.orEmpty()
        style?.let { LineLayers.render(it, route, positions, color) }
        binding.lineCard.showAnimated(shown != null)
        renderJourneyCardVisibility()
        if (shown == null) return
        binding.lineBadge.text = shown.line
        binding.lineBadge.backgroundTintList = ColorStateList.valueOf(color.toColorInt())
        binding.lineTitle.text = getString(R.string.line_title, shown.line)
        binding.lineDetail.text = when {
            shown.loading -> getString(R.string.line_loading)
            shown.route == null -> shown.error?.let { Texts.shortError(context, it) } ?: getString(R.string.line_no_route)
            shown.route.headsigns.isNotEmpty() -> shown.route.headsigns.take(3).joinToString(" · ") { getString(R.string.line_towards, it) }
            else -> resources.getQuantityString(R.plurals.line_stops, shown.route.stops.size, shown.route.stops.size)
        }
        if (fitCamera) shown.route?.let { fitShapes(it.shapes.flatten()) }
    }

    /** Encuadra unos puntos, dejando sitio abajo para la tarjeta. */
    private fun fitShapes(points: List<Coordinates>) {
        val map = map ?: return
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.latitude, it.longitude)) } }.build()
        val density = resources.displayMetrics.density
        val side = (40 * density).toInt()
        val bottom = (binding.lineCard.height.takeIf { it > 0 } ?: (110 * density).toInt()) + (24 * density).toInt()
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
        val binding = _binding ?: return
        when {
            manualRefresh == ManualRefresh.REQUESTED && state.refreshing -> manualRefresh = ManualRefresh.RUNNING
            manualRefresh == ManualRefresh.RUNNING && !state.refreshing -> {
                manualRefresh = ManualRefresh.NONE
                val error = state.lastError
                if (state.partialFailure) {
                    // Algo sí llegó: se explica qué falla y que lo demás va bien, sin alarmar.
                    showHint(Texts.partialExplain(requireContext(), state.failedModes), R.drawable.ic_warning, LONG_HINT_MS)
                } else if (error != null) {
                    showHint(Texts.shortError(requireContext(), error), R.drawable.ic_close)
                } else {
                    showHint(getString(R.string.refresh_done), R.drawable.ic_check)
                }
            }
        }
        binding.progress.isVisible = state.refreshing
        binding.statusIcon.isVisible = !state.refreshing
        binding.statusIcon.setImageResource(if (state.lastError != null || state.partialFailure) R.drawable.ic_warning else R.drawable.ic_refresh)
        renderRiding(state.ridingBike)
        val time = state.lastRefreshMillis?.let { DateFormat.getTimeFormat(requireContext()).format(Date(it)) }
        binding.status.text = when {
            state.partialFailure -> Texts.partialShort(requireContext(), state.failedModes)
            state.lastError != null -> Texts.shortError(requireContext(), state.lastError)
            time != null -> time
            else -> getString(R.string.loading)
        }
        binding.statusPill.contentDescription = listOfNotNull(
            if (state.partialFailure) Texts.partialExplain(requireContext(), state.failedModes) else state.lastError?.let { Texts.error(requireContext(), it) },
            time?.let { getString(R.string.updated_at, it) },
            getString(R.string.refresh),
        ).joinToString(". ")

        val loaded = style ?: return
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
        renderUser()

        if (following && (journey?.navigating == true || headingMode) && state.location != null && state.location != followedLocation) {
            followedLocation = state.location
            trackCamera()
        }
        if (centreOnNextFix && state.location != null) {
            centreOnNextFix = false
            if (onMap(state.location)) centreOn(state.location, LOCATE_ZOOM) else showOutsideHint()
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
        val context = requireContext().applicationContext
        renderJobs[mode] = viewLifecycleOwner.lifecycleScope.launch {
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
    private val hideHint = Runnable {
        val hint = _binding?.mapHint ?: return@Runnable
        hint.animate().alpha(0f).translationY(-hintTravel()).setDuration(HINT_FADE_MS)
            .withEndAction { _binding?.mapHint?.visibility = View.GONE }
    }

    private fun hintTravel() = 12 * resources.displayMetrics.density

    /** Aviso breve bajo los filtros (arriba, para no tapar los botones del mapa). */
    private fun showHint(text: String, @DrawableRes icon: Int, visibleMillis: Long = HINT_VISIBLE_MS) {
        val hint = _binding?.mapHint ?: return
        hint.removeCallbacks(hideHint)
        hint.animate().cancel()
        _binding?.mapHintText?.text = text
        _binding?.mapHintIcon?.setImageResource(icon)
        if (hint.visibility != View.VISIBLE) {
            hint.translationY = -hintTravel()
            hint.visibility = View.VISIBLE
        }
        hint.animate().alpha(1f).translationY(0f).setDuration(HINT_FADE_MS).start()
        hint.postDelayed(hideHint, visibleMillis)
    }

    private fun toggleRiding() {
        val riding = !(lastState?.ridingBike ?: false)
        viewModel.setRidingBike(riding)
        showHint(
            getString(if (riding) R.string.riding_on_snackbar else R.string.riding_off_snackbar),
            if (riding) R.drawable.ic_parking else R.drawable.ic_place_pedal_bike,
        )
    }

    private var renderedRiding: Boolean? = null

    /**
     * El círculo del color del tema va detrás del icono activo (bici o P) y se
     * desliza al cambiar; el otro icono queda en gris.
     */
    private fun renderRiding(riding: Boolean) {
        val binding = _binding ?: return
        if (renderedRiding == riding) return
        if (renderedRiding != null) TransitionManager.beginDelayedTransition(binding.ridingSwitch, ChangeBounds().setDuration(180))
        renderedRiding = riding
        val on = MaterialColors.getColor(binding.ridingSwitch, MR.attr.colorOnPrimary)
        val off = MaterialColors.getColor(binding.ridingSwitch, MR.attr.colorOnSurfaceVariant)
        binding.ridingThumb.layoutParams = (binding.ridingThumb.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = (if (riding) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
        }
        binding.ridingBikesIcon.imageTintList = ColorStateList.valueOf(if (riding) off else on)
        binding.ridingDocksIcon.imageTintList = ColorStateList.valueOf(if (riding) on else off)
        binding.ridingSwitch.contentDescription = getString(if (riding) R.string.riding_on else R.string.riding_off)
        TooltipCompat.setTooltipText(binding.ridingSwitch, binding.ridingSwitch.contentDescription)
    }

    /**
     * Con el diagnóstico activado, qué no funciona dicho para cualquiera:
     * "Tranvía sin datos · lo demás va bien". Una fuente de respaldo caída
     * con la principal bien no cuenta (ver FeatureSummary).
     */
    private fun renderConnection(summary: FeatureSummary?) {
        val binding = _binding ?: return
        val down = summary?.down.orEmpty()
        binding.connectionPill.showAnimated(down.isNotEmpty())
        if (summary == null || down.isEmpty()) return
        val context = requireContext()
        val names = down.map { Texts.featureName(context, it) }
        binding.connectionPillText.text = when {
            summary.looksLikeOwnConnection -> getString(R.string.health_pill_offline)
            summary.working.isEmpty() -> getString(R.string.health_pill_all)
            down.size == 1 -> getString(R.string.health_pill_one, Texts.capitalised(names[0]))
            else -> getString(R.string.health_pill_many, Texts.joinNames(context, names))
        }
        binding.connectionPill.contentDescription = binding.connectionPillText.text
    }


    private fun renderPlaces() {
        // En la pantalla de bloqueo no se enseñan (casa, trabajo…: cualquiera podría verlas).
        style?.getSourceAs<GeoJsonSource>(StopMarkers.PLACES_SOURCE_ID)?.setGeoJson(StopMarkers.places(if (locked) emptyList() else places))
    }

    private fun renderPicked() {
        val binding = _binding ?: return
        val point = picked
        style?.getSourceAs<GeoJsonSource>(StopMarkers.PICKED_SOURCE_ID)?.setGeoJson(StopMarkers.point(point?.position))
        binding.pickedCard.showAnimated(point != null)
        renderJourneyCardVisibility()
        if (point == null) return
        binding.pickedName.text = point.name
        binding.pickedDetail.text = point.detail
        binding.pickedDetail.isVisible = point.detail.isNotEmpty()
        binding.pickedSave.isVisible = point.savedId == null
    }

    private fun renderJourney(fitCamera: Boolean) {
        val binding = _binding ?: return
        val shown = journey
        renderJourneyCardVisibility()
        if (shown == null) return
        val context = requireContext()
        binding.journeyDuration.text = JourneyViews.duration(context, shown.journey.durationMillis)
        binding.journeyTimes.text = JourneyViews.times(context, shown.journey)
        JourneyViews.fillChips(binding.journeyChips, shown.journey)
        JourneyViews.fillLegs(binding.journeyLegs, shown.journey, biziByNumber(lastState?.allStops.orEmpty()), shown.destination)
        renderNavigation()
        if (fitCamera) {
            binding.journeyLegsScroll.isVisible = false
            binding.journeySteps.setIconResource(R.drawable.ic_expand_more)
            fitJourney(shown)
        }
    }

    /**
     * La ruta elegida no desaparece al buscar un sitio o ver una línea: su
     * tarjeta se aparta mientras tanto y vuelve al cerrarlos. Con una línea en
     * pantalla tampoco se dibuja (se mezclarían los dos trazados).
     */
    private fun renderJourneyCardVisibility() {
        val binding = _binding ?: return
        val shown = journey
        val covered = picked != null || line != null
        renderRoute()
        binding.journeyCard.showAnimated(shown != null && !covered)
        binding.journeyCard.post { updateMapPadding() }
    }

    /** La ruta en el mapa; navegando, con lo ya recorrido apagado y la próxima parada marcada. */
    private fun renderRoute() {
        val loaded = style ?: return
        val shown = journey
        RouteLayers.render(loaded, requireContext(), shown?.journey?.takeIf { line == null }, progress?.takeIf { shown?.navigating == true })
    }

    private var appliedBottomPadding = 0

    /**
     * El mapa sabe cuánto tapa la tarjeta de la ruta: el centro (donde se
     * sigue tu posición) queda en la parte visible. Sin esto, al abrir los
     * pasos la tarjeta crecía y tapaba el punto de tu ubicación.
     */
    private fun updateMapPadding() {
        val binding = _binding ?: return
        val map = map ?: return
        val card = binding.journeyCard
        // Por el estado, no por la vista: al ocultarse la tarjeta sigue "visible" mientras se anima.
        val cardShown = journey != null && picked == null && line == null
        val covered = if (cardShown && card.height > 0) {
            val mapTop = IntArray(2).also { binding.mapView.getLocationInWindow(it) }[1]
            val cardTop = IntArray(2).also { card.getLocationInWindow(it) }[1]
            (binding.mapView.height - (cardTop - mapTop)).coerceIn(0, binding.mapView.height / 2)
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
    private var pitchUnlock: PitchUnlock? = null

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
        val activity = activity as? MainActivity
        if (!requireContext().appContainer.deviceLocation.hasPermission()) {
            showHint(getString(R.string.nav_need_location), R.drawable.ic_my_location)
            activity?.requestLocation()
        }
        activity?.requestNotifications()
        viewModel.startNavigation()
        viewLifecycleOwner.lifecycleScope.launch {
            if (viewModel.consumeNavIntro()) showHint(getString(R.string.nav_intro), R.drawable.ic_navigation, LONG_HINT_MS)
        }
        following = true
        followedLocation = null
        viewModel.currentLocation?.takeIf { onMap(it) }?.let { centreOn(it, NAV_ZOOM) }
    }

    /** Navegando: qué toca ahora, con las paradas que faltan si se va en bus o tranvía. */
    private fun renderNavigation() {
        val binding = _binding ?: return
        val extras = NavExtras(onboard, departures, viewModel.biziPass.value, System.currentTimeMillis())
        NavigationCard.render(binding, journey, progress, biziByNumber(lastState?.allStops.orEmpty()), extras, boardAction(), locked)
    }

    /** Qué ofrece el botón de la tarjeta: subir al vehículo que toca o, con la bici cogida, dejarla. */
    private fun boardAction(): NavigationCard.BoardAction? {
        val shown = journey?.takeIf { it.navigating } ?: return null
        val target = viewModel.navBoardTarget()
        if (target != null) return NavigationCard.BoardAction.Board(target, shown.journey.legs[target].mode)
        return NavigationCard.BoardAction.LeaveBike.takeIf { onboard?.mode == LegMode.BIZI }
    }

    private fun onBoardTapped() {
        binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (boardAction()) {
            null -> Unit
            NavigationCard.BoardAction.LeaveBike -> viewModel.navLeaveBike()
            is NavigationCard.BoardAction.Board -> viewModel.navBoard()
        }
    }

    // --- Pantalla de bloqueo ---

    /** La app se ve sobre la pantalla de bloqueo (navegando): sólo la ruta, sin buscador, sitios guardados ni pestañas. */
    private var locked = false

    private fun renderLocked(value: Boolean) {
        val binding = _binding ?: return
        locked = value
        placesControl?.hidden = value
        placesControl?.render()
        renderNavigation()
        if (value) {
            binding.searchBar.showAnimated(false)
            binding.filtersRow.showAnimated(false)
            viewModel.pickPlace(null)
        } else {
            val hide = viewModel.navHideTabs.value && journey?.navigating == true
            binding.searchBar.showAnimated(!hide)
            binding.filtersRow.showAnimated(!hide)
        }
        renderPlaces()
    }

    /** Hace [action] ya o, en la pantalla de bloqueo, después de desbloquear. */
    private fun whenUnlocked(action: () -> Unit) {
        val activity = activity as? MainActivity
        if (!locked || activity == null) {
            action()
            return
        }
        showHint(getString(R.string.nav_lock_unlock), R.drawable.ic_lock)
        activity.requestUnlock(action)
    }

    private fun onNavEvent(event: NavEvent) {
        when (event) {
            NavEvent.Arrived -> {
                following = false
                showHint(getString(R.string.nav_arrived), R.drawable.ic_check)
            }
            NavEvent.BikeTaken -> showHint(getString(R.string.nav_bike_taken), R.drawable.ic_parking, LONG_HINT_MS)
            is NavEvent.BikeLeft -> showHint(
                if (event.cents > 0) getString(R.string.nav_bike_left, event.minutes, BiziFare.format(event.cents)) else getString(R.string.nav_bike_left_free, event.minutes),
                R.drawable.ic_check,
                LONG_HINT_MS,
            )
            is NavEvent.Boarded -> showHint(getString(R.string.nav_boarded), JourneyViews.icon(event.mode))
            is NavEvent.BiziWarning -> NavTexts.biziWarning(requireContext(), event.warning).let { (title, text) ->
                showHint("$title. $text", R.drawable.ic_warning, LONG_HINT_MS)
            }
            is NavEvent.GetOffNext -> showHint(getString(R.string.nav_get_off_next, event.stop), R.drawable.ic_warning, LONG_HINT_MS)
            NavEvent.OffRoute -> showHint(getString(R.string.nav_off_route_hint), R.drawable.ic_warning)
            is NavEvent.Redirected -> showHint(getString(R.string.nav_redirected, event.previous, event.station, resources.getQuantityString(R.plurals.nav_free_docks, event.docks, event.docks)), R.drawable.ic_parking, LONG_HINT_MS)
            is NavEvent.PickupChanged -> NavTexts.dockAlert(requireContext(), event).let { (title, text) ->
                showHint("$title. $text", R.drawable.ic_bike, LONG_HINT_MS)
            }
            is NavEvent.LowBikes -> NavTexts.dockAlert(requireContext(), event).let { (title, text) ->
                showHint("$title. $text", R.drawable.ic_warning, LONG_HINT_MS)
            }
            is NavEvent.LowDocks -> NavTexts.dockAlert(requireContext(), event).let { (title, text) ->
                showHint("$title. $text", R.drawable.ic_warning, LONG_HINT_MS)
            }
        }
    }

    /** Abre o cierra los tramos de la ruta, con la tarjeta creciendo hacia arriba. */
    private fun toggleLegs() {
        val binding = _binding ?: return
        val scroll = binding.journeyLegsScroll
        val expand = !scroll.isVisible
        TransitionManager.beginDelayedTransition(binding.root as ViewGroup, AutoTransition().setDuration(200))
        scroll.isVisible = expand
        binding.journeySteps.setIconResource(if (expand) R.drawable.ic_expand_less else R.drawable.ic_expand_more)
        scroll.layoutParams = scroll.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        if (expand) scroll.capHeight(0.45)
    }

    private fun fitJourney(shown: ShownJourney) {
        val map = map ?: return
        val points = shown.journey.legs.flatMap { leg -> leg.shape.ifEmpty { listOf(leg.from.position, leg.to.position) } }
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.latitude, it.longitude)) } }.build()
        val density = resources.displayMetrics.density
        val side = (48 * density).toInt()
        val top = (150 * density).toInt()
        // La tarjeta de la ruta ocupa la parte de abajo: se deja sitio para que no tape el destino.
        val bottom = (binding.journeyCard.height.takeIf { it > 0 } ?: (140 * density).toInt()) + (32 * density).toInt()
        // El mapa ya descuenta lo que tapa la tarjeta (updateMapPadding): no se cuenta dos veces.
        val extra = (bottom - appliedBottomPadding).coerceAtLeast((32 * density).toInt())
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, side, top, side, extra), ROUTE_ANIMATION_MS)
    }


    /** Guarda lo que se ve en el centro del mapa, con el zoom de ahora. */
    private fun saveCurrentView() {
        val camera = map?.cameraPosition ?: return
        val target = camera.target ?: return
        PlaceDialogs.saveNew(requireContext(), viewModel, Coordinates(target.latitude, target.longitude), "", "", camera.zoom, ::onPlaceSaved)
    }

    private fun savePicked(point: PlacePoint) {
        val position = point.position ?: return
        PlaceDialogs.saveNew(requireContext(), viewModel, position, point.name, PlacePoint.addressOf(point, getString(R.string.map_point))) {
            viewModel.pickPlace(null)
            onPlaceSaved(it)
        }
    }

    private fun onPlaceSaved(name: String) = showHint(getString(R.string.place_saved, name), R.drawable.ic_bookmark)

    private fun onMapTapped(map: MapLibreMap, point: LatLng): Boolean {
        val screen = map.projection.toScreenLocation(point)
        val slop = TOUCH_SLOP_DP * resources.displayMetrics.density
        val area = RectF(screen.x - slop, screen.y - slop, screen.x + slop, screen.y + slop)
        // Primero las ubicaciones guardadas: van dibujadas encima de las paradas.
        map.queryRenderedFeatures(area, *StopMarkers.placeLayers)
            .firstNotNullOfOrNull { it.getStringProperty(StopMarkers.PROP_PLACE_ID) }
            ?.let { id -> places.firstOrNull { it.id == id } }
            ?.let { place ->
                viewModel.pickPlace(PlacePoint(place.name, place.address.ifEmpty { getString(R.string.search_saved) }, place.position, savedId = place.id))
                return true
            }
        val features = map.queryRenderedFeatures(area, *StopMarkers.touchableLayers)
        val key = features.firstNotNullOfOrNull { it.getStringProperty(StopMarkers.PROP_KEY) }?.let { StopKey.decode(it) }
        if (key != null) {
            StopSheetFragment.show(childFragmentManager, key)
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
        val extra = _binding?.pickedExtra ?: return
        val text = details?.let { PlaceInfoSheet.summary(requireContext(), it) }.orEmpty()
        extra.text = text
        extra.isVisible = text.isNotEmpty()
    }

    private fun centreOn(position: Coordinates, zoom: Double) {
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(position.latitude, position.longitude), zoom), PLACE_ANIMATION_MS)
    }

    /** Si la posición cae dentro del mapa (fuera no hay teselas ni paradas). */
    private fun onMap(position: Coordinates): Boolean = position in MapStyleLoader.TILES_AREA

    private fun showOutsideHint() = showHint(getString(R.string.locate_outside), R.drawable.ic_my_location)

    override fun onStart() {
        super.onStart()
        _binding?.mapView?.onStart()
    }

    override fun onResume() {
        super.onResume()
        _binding?.mapView?.onResume()
    }

    override fun onPause() {
        _binding?.mapView?.onPause()
        super.onPause()
    }

    override fun onStop() {
        map?.cameraPosition?.let { camera ->
            camera.target?.let { viewModel.saveFraming(MapFraming(Coordinates(it.latitude, it.longitude), camera.zoom)) }
        }
        _binding?.mapView?.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        _binding?.mapView?.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        _binding?.mapView?.onLowMemory()
    }

    override fun onDestroyView() {
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderJobs.values.forEach { it.cancel() }
        renderJobs.clear()
        placesControl = null
        compassButton = null
        binding.mapView.onDestroy()
        map = null
        pitchUnlock = null
        style = null
        renderedByMode.clear()
        _binding = null
        super.onDestroyView()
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
        const val REQUEST_SEARCH = "map_search"
        const val NAV_ZOOM = 17.2

        /** Al ir a tu ubicación con el botón (o al primer GPS). */
        const val LOCATE_ZOOM = 16.8

        /**
         * Inclinación del mapa navegando, y la máxima a mano (grados). CoMaps llega a 55°, pero con
         * un campo de visión de 60° (MapLibre: 37°, y no deja cambiarlo): lo alto de la pantalla mira
         * a 85° de la vertical. Con 70° aquí se mira a 88°: se ve igual de lejos sin llegar al
         * horizonte (más allá, el motor carga teselas hasta 100 veces más lejos).
         */
        const val NAV_TILT = 50.0
        const val MAX_TILT = 70.0
        const val SHOVE_DEGREES_PER_PIXEL = 0.1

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

        /** Gestos (ver tuneGestures): giro desde 10° (MapLibre: 15,3°); inclinar, 28 dp en vertical (±15°). */
        const val ROTATE_THRESHOLD_DEGREES = 10f
        const val TILT_THRESHOLD_DP = 28f
        const val TILT_MAX_ANGLE_DEGREES = 15f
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
