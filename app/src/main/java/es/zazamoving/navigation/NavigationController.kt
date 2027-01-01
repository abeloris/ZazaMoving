package es.zazamoving.navigation

import android.app.Application
import es.zazamoving.R
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.JourneyStops
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.navigation.BiziFare
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.navigation.BiziPickup
import es.zazamoving.core.navigation.BiziRedirect
import es.zazamoving.core.navigation.Boarding
import es.zazamoving.core.navigation.Departures
import es.zazamoving.core.navigation.LiveDepartures
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.navigation.NavigationTracker
import es.zazamoving.core.navigation.Onboard
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.transport.biziByNumber
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.StopRepository
import es.zazamoving.ui.ShownJourney
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import es.zazamoving.core.ui.R as UiR

/** Cosas que pasan navegando y que el mapa cuenta con un aviso breve. */
sealed interface NavEvent {
    /** La estación de llegada se quedó sin anclajes y se cambió por otra. */
    data class Redirected(val station: String, val docks: Int, val previous: String) : NavEvent

    /**
     * La estación de llegada se está quedando sin anclajes y no se cambia:
     * no hay otra con sitio cerca ([searched]) o la alternativa está desactivada.
     */
    data class LowDocks(val station: String, val docks: Int, val searched: Boolean, val outOfService: Boolean = false) : NavEvent

    /** Yendo a coger la bici: la estación de salida se quedó sin bicis y se cambió por otra. */
    data class PickupChanged(val station: String, val bikes: Int, val previous: String) : NavEvent

    /** Yendo a coger la bici: la estación se queda sin bicis y no se cambia (no hay otra o está desactivado). */
    data class LowBikes(val station: String, val bikes: Int, val searched: Boolean, val outOfService: Boolean = false) : NavEvent

    /** "He cogido la bici": el mapa pasa a anclajes libres y empieza el cronómetro. */
    data object BikeTaken : NavEvent

    /** Se dejó la bici (con el botón o al llegar a la estación): cuánto duró y costó. */
    data class BikeLeft(val minutes: Int, val cents: Int) : NavEvent

    /** "Estoy en el bus / tranvía". */
    data class Boarded(val mode: LegMode) : NavEvent

    /** Aviso del cronómetro de la Bizi (también va como notificación). */
    data class BiziWarning(val warning: BiziFare.Warning) : NavEvent

    data object Arrived : NavEvent

    /** Varias lecturas seguidas lejos de la ruta. */
    data object OffRoute : NavEvent

    /** En bus o tranvía, la próxima parada es la de bajar. */
    data class GetOffNext(val stop: String) : NavEvent
}

/**
 * Navegación: con cada posición (o cada pocos segundos) calcula por dónde va el
 * viaje y actualiza la notificación. "He cogido la bici" / "Estoy en el bus" pasan
 * al modo de ese vehículo: cronómetro y estación alternativa en Bizi, bajada
 * calculada desde la subida real en bus y tranvía.
 */
class NavigationController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val preferences: AppPreferences,
    private val stops: StopRepository,
    private val arrivals: ArrivalsRepository,
    private val location: StateFlow<Coordinates?>,
    private val lastFixMillis: () -> Long,
    private val journey: () -> ShownJourney?,
    private val setJourney: (ShownJourney) -> Unit,
) {
    private val _progress = MutableStateFlow<NavProgress?>(null)
    val progress: StateFlow<NavProgress?> = _progress.asStateFlow()

    /** En qué vehículo se va ahora (confirmado con el botón), o null. */
    private val _onboard = MutableStateFlow<Onboard?>(null)
    val onboard: StateFlow<Onboard?> = _onboard.asStateFlow()

    /** Esperando el bus o el tranvía: cuándo pasan de verdad los próximos de la línea. */
    private val _departures = MutableStateFlow<LiveDepartures?>(null)
    val departures: StateFlow<LiveDepartures?> = _departures.asStateFlow()

    private val _events = MutableSharedFlow<NavEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<NavEvent> = _events.asSharedFlow()

    private var job: Job? = null

    /** Estaciones ya descartadas por llenas en este viaje (para no volver a ellas). */
    private val fullStations = mutableSetOf<String>()

    /** Estaciones de salida que se quedaron sin bicis en este viaje (no se vuelve a ellas). */
    private val emptyStations = mutableSetOf<String>()

    /** Estaciones de llegada de las que ya se avisó que no tienen sitio (un aviso por estación). */
    private val warnedStations = mutableSetOf<String>()
    private var lastBiziRefresh = 0L
    private var lastDeparturesFetch = 0L

    /** Minuto del último aviso del cronómetro dado en este uso de la bici. */
    private var lastWarningMinutes = -1

    /** Tramo en el que ya se avisó de bajar en la próxima. */
    private var getOffWarnedLeg = -1

    init {
        // "Estoy en el bus" / "He cogido la bici" / "He dejado la bici" desde la notificación
        // (sin desbloquear, como el botón de la tarjeta). "Terminar" va por la app, que lo confirma.
        scope.launch { NavigationStatus.quickActions.collect { quickAction() } }
    }

    /** [resume]: se vuelve a una navegación que ya estaba en marcha (la app se cerró): se recupera el vehículo. */
    fun start(resume: Boolean = false) {
        job?.cancel()
        _progress.value = null
        _departures.value = null
        fullStations.clear()
        emptyStations.clear()
        warnedStations.clear()
        lastWarningMinutes = -1
        getOffWarnedLeg = -1
        val ticks = flow { while (true) { emit(Unit); delay(TICK_MILLIS) } }
        NavigationService.start(application)
        job = scope.launch {
            val saved = if (resume) preferences.onboard.first() else null
            setOnboard(saved?.takeIf { journey()?.journey?.legs?.getOrNull(it.legIndex)?.mode == it.mode })
            saved?.let { lastWarningMinutes = ((System.currentTimeMillis() - it.sinceMillis) / 60_000).toInt() - 1 }
            combine(location, ticks) { position, _ -> position }.collect { step(it) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _progress.value = null
        _departures.value = null
        NavigationStatus.update(null)
        NavigationService.stop(application)
        if (_onboard.value?.mode == LegMode.BIZI) scope.launch { preferences.setRidingBike(false) }
        if (_onboard.value != null) setOnboard(null)
    }

    /** El tramo en vehículo que el botón confirmaría ahora (null = no hay botón). */
    fun boardTarget(): Int? {
        val shown = journey()?.takeIf { it.navigating } ?: return null
        return Boarding.target(shown.journey, _progress.value, _onboard.value)
    }

    /** Lo que ofrece ahora el botón (de la tarjeta o de la notificación). */
    fun quickActionNow(): NavigationStatus.QuickAction? {
        val shown = journey()?.takeIf { it.navigating } ?: return null
        val target = boardTarget()
        if (target != null) {
            return when (shown.journey.legs[target].mode) {
                LegMode.BIZI -> NavigationStatus.QuickAction.BOARD_BIKE
                LegMode.TRAM -> NavigationStatus.QuickAction.BOARD_TRAM
                else -> NavigationStatus.QuickAction.BOARD_BUS
            }
        }
        return NavigationStatus.QuickAction.LEAVE_BIKE.takeIf { _onboard.value?.mode == LegMode.BIZI }
    }

    private fun quickAction() {
        when (quickActionNow()) {
            null -> Unit
            NavigationStatus.QuickAction.LEAVE_BIKE -> leaveBike()
            else -> board()
        }
    }

    /** "He cogido la bici" / "Estoy en el bus / tranvía". */
    fun board() {
        val shown = journey()?.takeIf { it.navigating } ?: return
        val index = Boarding.target(shown.journey, _progress.value, _onboard.value) ?: return
        val mode = shown.journey.legs[index].mode
        if (_onboard.value?.mode == LegMode.BIZI) endBike() // de la bici al bus, sin pasar por "He dejado la bici"
        val now = System.currentTimeMillis()
        setOnboard(Onboard(index, mode, now))
        _departures.value = null
        if (mode == LegMode.BIZI) {
            lastWarningMinutes = -1
            scope.launch { preferences.setRidingBike(true) }
            _events.tryEmit(NavEvent.BikeTaken)
        } else {
            _events.tryEmit(NavEvent.Boarded(mode))
        }
        // Se recalcula ya, sin esperar a la próxima posición: la tarjeta cambia al momento.
        scope.launch { step(location.value) }
    }

    /** "He dejado la bici": para el cronómetro y el mapa vuelve a contar bicis. */
    fun leaveBike() {
        val onboard = _onboard.value?.takeIf { it.mode == LegMode.BIZI } ?: return
        endBike()
        // El viaje sigue en el tramo siguiente (andando); si la bici era lo último, se ha llegado.
        val shown = journey()?.takeIf { it.navigating } ?: return
        val next = onboard.legIndex + 1
        if (next > shown.journey.legs.lastIndex) {
            _progress.value = NavProgress(onboard.legIndex, NavPhase.ARRIVED, 0.0, located = true)
            arrived(shown)
            setJourney(shown.copy(navigating = false))
            stop()
            return
        }
        val current = _progress.value
        if (current == null || current.legIndex < next) _progress.value = NavProgress(next, NavPhase.WALKING, metersToLegEnd = null)
        scope.launch { step(location.value) }
    }

    /**
     * Se ha llegado: aviso en el mapa y, si la app no está a la vista (móvil
     * en el bolsillo), también una notificación, porque la de navegación se va.
     */
    private fun arrived(shown: ShownJourney) {
        _events.tryEmit(NavEvent.Arrived)
        if (NavigationStatus.appVisible) return
        val place = shown.destination.ifEmpty { shown.journey.legs.last().to.name }
        NavigationService.alert(
            application,
            application.getString(UiR.string.nav_arrived) to application.getString(UiR.string.nav_arrived_detail, place),
        )
    }

    private fun endBike() {
        val onboard = _onboard.value?.takeIf { it.mode == LegMode.BIZI } ?: return
        val elapsed = System.currentTimeMillis() - onboard.sinceMillis
        setOnboard(null)
        scope.launch {
            preferences.setRidingBike(false)
            val cents = BiziFare.costCents(preferences.biziPass.first(), elapsed)
            _events.tryEmit(NavEvent.BikeLeft((elapsed / 60_000).toInt(), cents))
        }
    }

    private fun setOnboard(value: Onboard?) {
        _onboard.value = value
        scope.launch { preferences.setOnboard(value) }
    }

    private suspend fun step(position: Coordinates?) {
        val shown = journey()?.takeIf { it.navigating } ?: return
        val now = System.currentTimeMillis()
        // Sin una posición reciente (GPS perdido, app en segundo plano), se sigue por la hora.
        val fresh = position?.takeIf { now - lastFixMillis() < STALE_FIX_MILLIS }
        val progress = NavigationTracker.progress(shown.journey, fresh, now, _progress.value, _onboard.value)
        _progress.value = progress
        if (progress.phase == NavPhase.ARRIVED) {
            endBike()
            arrived(shown)
            setJourney(shown.copy(navigating = false))
            stop()
            return
        }
        // Se ha pasado del tramo en el que se iba: se ha bajado (o dejado la bici al llegar a la estación).
        _onboard.value?.let { onboard ->
            if (progress.legIndex > onboard.legIndex) {
                if (onboard.mode == LegMode.BIZI) endBike() else setOnboard(null)
            }
        }
        if (progress.offRouteCount == NavigationTracker.OFF_ROUTE_WARN_COUNT) _events.tryEmit(NavEvent.OffRoute)
        val leg = shown.journey.legs[progress.legIndex]
        // Las estaciones (de la base de datos) sólo hacen falta yendo en Bizi: no se leen en cada posición.
        val needsStations = leg.mode == LegMode.BIZI || shown.journey.legs.getOrNull(progress.legIndex + 1)?.mode == LegMode.BIZI
        val stations = if (needsStations) stops.stops.first().filterIsInstance<BiziStation>() else emptyList()
        val pass = preferences.biziPass.first()
        biziTimer(pass, now)
        getOffAlert(shown, progress)
        updateDepartures(shown, progress, now)
        publishNotification(shown, progress, now, biziByNumber(stations), pass)

        pickupCheck(shown, progress, fresh, stations, now)

        // Llegando en bici: si la estación se ha llenado, otra cerca del destino.
        val cycling = progress.phase == NavPhase.CYCLING
        val remaining = progress.metersToLegEnd ?: return
        if (!cycling || fresh == null || remaining > BiziRedirect.APPROACH_METERS) return
        if (now - lastBiziRefresh > BIZI_REFRESH_MILLIS) {
            lastBiziRefresh = now
            stops.refresh(setOf(TransportMode.BIZI), force = true)
        }
        val target = leg.to.biziNumber?.let { number -> stations.firstOrNull { it.number == number } } ?: return
        if (!BiziRedirect.needsAlternative(target)) return
        val smart = preferences.smartBiziStations.first()
        fullStations += target.key.apiId
        val alternative = if (smart) {
            val destination = BiziRedirect.finalDestination(shown.journey, progress.legIndex)
            BiziRedirect.alternative(stations, fresh, destination, fullStations)
        } else {
            null
        }
        // Con el móvil en el bolsillo el aviso del mapa no se ve: también va como notificación (que suena).
        val event = if (alternative != null) {
            setJourney(shown.copy(journey = BiziRedirect.redirect(shown.journey, progress.legIndex, alternative, fresh)))
            NavEvent.Redirected(alternative.name, alternative.docksAvailable, target.name)
        } else {
            if (!warnedStations.add(target.key.apiId)) return
            NavEvent.LowDocks(target.name, target.docksAvailable, searched = smart, outOfService = !target.inService)
        }
        _events.tryEmit(event)
        NavigationService.alert(application, NavTexts.dockAlert(application, event))
    }

    /**
     * Andando a coger la bici: si la estación de salida se queda sin bicis, otra
     * cercana con bicis (o, si no hay o está desactivado, un aviso).
     */
    private suspend fun pickupCheck(shown: ShownJourney, progress: NavProgress, fresh: Coordinates?, stations: List<BiziStation>, now: Long) {
        val walk = shown.journey.legs[progress.legIndex]
        val bike = shown.journey.legs.getOrNull(progress.legIndex + 1)
        if (walk.mode != LegMode.WALK || bike?.mode != LegMode.BIZI || _onboard.value != null || fresh == null) return
        val remaining = progress.metersToLegEnd ?: return
        if (remaining > BiziPickup.APPROACH_METERS) return
        if (now - lastBiziRefresh > BIZI_REFRESH_MILLIS) {
            lastBiziRefresh = now
            stops.refresh(setOf(TransportMode.BIZI), force = true)
        }
        val target = walk.to.biziNumber?.let { number -> stations.firstOrNull { it.number == number } } ?: return
        if (!BiziPickup.needsAlternative(target)) return
        val smart = preferences.smartBiziStations.first()
        emptyStations += target.key.apiId
        val alternative = if (smart) BiziPickup.alternative(stations, fresh, target.position, bike.to.position, emptyStations) else null
        val event = if (alternative != null) {
            setJourney(shown.copy(journey = BiziPickup.redirect(shown.journey, progress.legIndex, alternative, fresh)))
            NavEvent.PickupChanged(alternative.name, alternative.bikesAvailable, target.name)
        } else {
            if (!warnedStations.add("pick:" + target.key.apiId)) return
            NavEvent.LowBikes(target.name, target.bikesAvailable, searched = smart, outOfService = !target.inService)
        }
        _events.tryEmit(event)
        NavigationService.alert(application, NavTexts.dockAlert(application, event))
    }

    /** Con la bici cogida: avisa cinco minutos antes de que empiece a cobrar más, y al empezar. */
    private fun biziTimer(pass: BiziPass, now: Long) {
        val onboard = _onboard.value?.takeIf { it.mode == LegMode.BIZI } ?: return
        val warning = BiziFare.due(pass, now - onboard.sinceMillis, lastWarningMinutes) ?: return
        lastWarningMinutes = warning.atMinutes
        _events.tryEmit(NavEvent.BiziWarning(warning))
        NavigationService.alert(application, NavTexts.biziWarning(application, warning))
    }

    /**
     * Ya en el bus o el tranvía (confirmado), cuando la siguiente es la parada
     * de bajar: un aviso que suena, para no pasarse mirando el móvil o sin mirarlo.
     */
    private fun getOffAlert(shown: ShownJourney, progress: NavProgress) {
        val onboard = _onboard.value ?: return
        if (onboard.mode == LegMode.BIZI || onboard.legIndex != progress.legIndex || getOffWarnedLeg == progress.legIndex) return
        val leg = shown.journey.legs[progress.legIndex]
        if (!NavTexts.getOffNext(leg, progress)) return
        getOffWarnedLeg = progress.legIndex
        _events.tryEmit(NavEvent.GetOffNext(leg.to.name))
        NavigationService.alert(
            application,
            application.getString(UiR.string.nav_get_off_next_title) to application.getString(UiR.string.nav_get_off_next, leg.to.name),
        )
    }

    /**
     * Esperando el bus o el tranvía (o llegando andando a su parada): los
     * próximos de la línea en tiempo real, cada [DEPARTURES_MILLIS].
     */
    private suspend fun updateDepartures(shown: ShownJourney, progress: NavProgress, now: Long) {
        val legs = shown.journey.legs
        val index = when {
            progress.phase == NavPhase.WAITING -> progress.legIndex
            progress.phase == NavPhase.WALKING && Boarding.target(shown.journey, progress, _onboard.value) == progress.legIndex + 1 -> progress.legIndex + 1
            else -> null
        }?.takeIf { (legs[it].mode == LegMode.BUS || legs[it].mode == LegMode.TRAM) && _onboard.value?.legIndex != it }
        if (index == null) {
            _departures.value = null
            return
        }
        val current = _departures.value
        if (current?.legIndex == index && now - lastDeparturesFetch < DEPARTURES_MILLIS) return
        lastDeparturesFetch = now
        val leg = legs[index]
        val all = stops.stops.first()
        val key = JourneyStops.boardingStop(leg, all)
        val stop = key?.let { k -> all.firstOrNull { it.key == k } }
        val outcome = stop?.let { arrivals.arrivals(it) }
        val minutes = (outcome as? Outcome.Success)?.value?.let { Departures.forLine(it.arrivals, leg.line, leg.headsign) }
        // Sin datos (fallo, o la línea no aparece), mejor nada que unos minutos viejos.
        _departures.value = minutes?.takeIf { it.isNotEmpty() }?.let { LiveDepartures(index, it) }
    }

    /** Lo que enseña la notificación de navegación, con el avance por la hora del viaje. */
    private fun publishNotification(shown: ShownJourney, progress: NavProgress, now: Long, bizi: Map<String, BiziStation>, pass: BiziPass) {
        val onboard = _onboard.value
        val extras = NavExtras(onboard, _departures.value, pass, now)
        val text = NavTexts.describe(application, shown, progress, bizi, extras) ?: return
        val journey = shown.journey
        // El avance, con la llegada prevista de ahora (no la del plan): si el bus va tarde, la barra espera.
        val total = (text.arrivalMillis - journey.startMillis).coerceAtLeast(1)
        val percent = ((now - journey.startMillis) * 100 / total).toInt().coerceIn(0, 100)
        val since = onboard?.takeIf { it.mode == LegMode.BIZI }?.sinceMillis
        val legs = journey.legs.map { it.mode to (it.endMillis - it.startMillis).coerceAtLeast(60_000) }
        NavigationStatus.update(NavigationStatus.Shown(text, percent, since, quickActionNow(), legs, progress.legIndex))
    }

    private companion object {
        const val TICK_MILLIS = 10_000L
        const val STALE_FIX_MILLIS = 60_000L
        const val BIZI_REFRESH_MILLIS = 30_000L
        const val DEPARTURES_MILLIS = 30_000L
    }
}
