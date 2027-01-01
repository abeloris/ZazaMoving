package es.zazamoving.navigation

import android.content.Context
import es.zazamoving.R
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.navigation.BiziFare
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.navigation.LiveDepartures
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.navigation.NavigationTracker
import es.zazamoving.core.navigation.Onboard
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.ui.Texts
import es.zazamoving.ui.ShownJourney
import es.zazamoving.ui.journey.JourneyViews
import es.zazamoving.core.ui.R as UiR

/** Qué toca ahora, en palabras: lo mismo en la tarjeta del mapa y en la notificación. */
data class NavText(
    val instruction: String,
    /** Detalles cortos ("350 m", "Quedan 3 paradas", "llegada 12:34"…). */
    val details: List<String>,
    val mode: LegMode,
    /** En bus o tranvía: "Próxima: X · Bajada: Y" (para la notificación). */
    val stopsLine: String? = null,
    /** Con la bici cogida: lo que se lleva gastado ("gratis", "0,50 €"). */
    val biziCost: String? = null,
    /** Hora prevista de llegada al destino (va aparte: cabecera de la tarjeta y de la notificación). */
    val arrivalMillis: Long = 0,
    /**
     * Lo más urgente en muy corto ("350 m", "3 min", "2 paradas"), para la
     * píldora de la barra de estado (Android 16) y para destacar en la tarjeta.
     */
    val chip: String? = null,
)

/** Lo que la navegación sabe además del avance: el vehículo confirmado y los próximos pasos en tiempo real. */
data class NavExtras(
    val onboard: Onboard? = null,
    val departures: LiveDepartures? = null,
    val pass: BiziPass = BiziPass.YEAR_OR_MONTH,
    val nowMillis: Long = System.currentTimeMillis(),
)

object NavTexts {

    fun describe(context: Context, shown: ShownJourney, now: NavProgress, bizi: Map<String, BiziStation>, extras: NavExtras = NavExtras()): NavText? {
        val leg = shown.journey.legs.getOrNull(now.legIndex) ?: return null
        val res = context.resources
        val isLast = now.legIndex == shown.journey.legs.lastIndex
        val distance = Texts.distance(context, now.metersToLegEnd)
        val onboard = extras.onboard?.takeIf { it.legIndex == now.legIndex }
        val details = mutableListOf<String>()
        var stopsLine: String? = null
        var chip: String? = null
        // Lo que puede fallar va primero: es lo que hay que saber antes que nada.
        if (now.offRoute) details += context.getString(UiR.string.nav_off_route)
        if (!now.located) details += context.getString(UiR.string.nav_no_location)
        // Con la bici cogida, lo gastado va en el cronómetro (tarjeta y notificación), sea cual sea la fase.
        val biziCost = extras.onboard?.takeIf { it.mode == LegMode.BIZI }?.let { bike ->
            val elapsed = extras.nowMillis - bike.sinceMillis
            costText(context, BiziFare.costCents(extras.pass, elapsed), elapsed)
        }
        val instruction = when (now.phase) {
            NavPhase.WALKING -> {
                distance?.let { details += it }
                chip = distance
                // Llegando a la parada: cuándo pasa de verdad el próximo.
                extras.departures?.takeIf { it.legIndex == now.legIndex + 1 }?.let { details += departuresText(context, it) }
                context.getString(UiR.string.nav_walk_to, if (isLast) shown.destination.ifEmpty { context.getString(UiR.string.route_destination) } else leg.to.name)
            }
            NavPhase.UNLOCKING -> {
                leg.from.biziNumber?.let { bizi[it] }?.let {
                    details += res.getQuantityString(UiR.plurals.bizi_bikes, it.bikesAvailable, it.bikesAvailable)
                }
                context.getString(UiR.string.nav_unlock, leg.from.name)
            }
            NavPhase.CYCLING -> {
                distance?.let { details += it }
                chip = distance
                leg.to.biziNumber?.let { bizi[it] }?.let {
                    details += res.getQuantityString(UiR.plurals.bizi_free_docks, it.docksAvailable, it.docksAvailable)
                }
                context.getString(UiR.string.nav_cycle_to, leg.to.name)
            }
            NavPhase.WAITING -> {
                val live = extras.departures?.takeIf { it.legIndex == now.legIndex }
                details += if (live != null) {
                    context.getString(UiR.string.nav_wait_live, leg.from.name, departuresText(context, live))
                } else {
                    context.getString(UiR.string.nav_wait_detail, leg.from.name, JourneyViews.time(context, leg.startMillis))
                }
                val first = live?.minutes?.firstOrNull()
                chip = when {
                    first == null -> JourneyViews.time(context, leg.startMillis)
                    first <= 0 -> context.getString(UiR.string.nav_chip_now)
                    else -> context.getString(UiR.string.nav_chip_minutes, first)
                }
                context.getString(UiR.string.nav_wait, modeName(context, leg.mode), leg.line.orEmpty(), leg.headsign.orEmpty())
            }
            NavPhase.RIDING -> {
                details += res.getQuantityString(UiR.plurals.nav_stops_left, now.stopsLeft, now.stopsLeft)
                // Ya subido, la hora de bajada sale de la marcha real, no del horario.
                val getOff = NavigationTracker.legEndEta(leg, now, onboard, extras.nowMillis)
                details += context.getString(UiR.string.nav_riding_detail_at, leg.to.name, JourneyViews.time(context, getOff))
                onboard?.let { details += context.getString(UiR.string.nav_onboard_for, minutes(extras.nowMillis - it.sinceMillis)) }
                val next = now.upcomingStops.firstOrNull()
                if (next != null && now.upcomingStops.size > 1) {
                    stopsLine = context.getString(UiR.string.nav_stops_line, next.name, leg.to.name)
                }
                chip = res.getQuantityString(UiR.plurals.nav_chip_stops, now.stopsLeft, now.stopsLeft)
                // La siguiente es la de bajar (mismo criterio que el aviso que suena): se dice tal cual.
                if (getOffNext(leg, now)) {
                    context.getString(UiR.string.nav_get_off_now, leg.to.name)
                } else {
                    context.getString(UiR.string.nav_riding, modeName(context, leg.mode), leg.line.orEmpty(), leg.headsign.orEmpty())
                }
            }
            NavPhase.ARRIVED -> context.getString(UiR.string.nav_arrived)
        }
        val arrival = NavigationTracker.arrivalEta(shown.journey, now, extras.onboard, extras.nowMillis)
        return NavText(instruction, details, leg.mode, stopsLine, biziCost, arrival, chip)
    }

    /**
     * En bus o tranvía, la próxima parada es la de bajar. Sin paradas
     * intermedias conocidas siempre "queda 1": entonces, por la distancia.
     */
    fun getOffNext(leg: Leg, now: NavProgress): Boolean {
        if (now.phase != NavPhase.RIDING || !now.located || now.stopsLeft != 1) return false
        return leg.stops.isNotEmpty() || (now.metersToLegEnd ?: Double.MAX_VALUE) <= GET_OFF_METERS
    }

    const val GET_OFF_METERS = 500.0

    /** "Llegada 12:34". */
    fun arrival(context: Context, text: NavText): String =
        context.getString(UiR.string.nav_arrive_at, JourneyViews.time(context, text.arrivalMillis))

    /** "Quedan 18 min" hasta el destino. */
    fun remaining(context: Context, text: NavText, nowMillis: Long): String =
        context.getString(UiR.string.nav_remaining, JourneyViews.duration(context, (text.arrivalMillis - nowMillis).coerceAtLeast(0)))

    private fun modeName(context: Context, mode: LegMode): String =
        context.getString(if (mode == LegMode.TRAM) UiR.string.mode_tram_lower else UiR.string.mode_bus_lower)

    private fun minutes(millis: Long): Int = (millis / 60_000).toInt().coerceAtLeast(0)

    /** "pasa en 3 y 14 min", "está llegando · luego en 12 min". */
    fun departuresText(context: Context, live: LiveDepartures): String {
        val first = live.minutes.first()
        val rest = live.minutes.drop(1).take(1)
        val head = if (first <= 0) context.getString(UiR.string.nav_departure_now) else context.getString(UiR.string.nav_departure_in, first)
        return if (rest.isEmpty()) head else context.getString(UiR.string.nav_departure_then, head, rest.first())
    }

    /** "gratis", "0,50 €", con lo que queda de la franja gratis si aún lo es. */
    private fun costText(context: Context, cents: Int, elapsedMillis: Long): String {
        if (cents > 0) return BiziFare.format(cents)
        val left = BiziFare.BAND_MINUTES - minutes(elapsedMillis)
        return context.getString(UiR.string.nav_bike_free_left, left.coerceAtLeast(0))
    }

    /** Título y texto del aviso de la estación de salida o de llegada (notificación y aviso en el mapa). */
    fun dockAlert(context: Context, event: NavEvent): Pair<String, String> {
        val res = context.resources
        return when (event) {
            is NavEvent.Redirected -> context.getString(UiR.string.nav_dock_changed_title, event.station) to
                context.getString(UiR.string.nav_dock_changed, event.previous, res.getQuantityString(UiR.plurals.nav_free_docks, event.docks, event.docks))
            is NavEvent.LowDocks -> if (event.outOfService) {
                context.getString(UiR.string.nav_dock_closed_title, event.station) to
                    context.getString(if (event.searched) UiR.string.nav_dock_closed_none else UiR.string.nav_dock_closed_no_smart)
            } else {
                context.getString(UiR.string.nav_dock_low_title, event.station) to context.getString(
                    if (event.searched) UiR.string.nav_dock_low_none else UiR.string.nav_dock_low_no_smart,
                    res.getQuantityString(UiR.plurals.nav_free_docks, event.docks, event.docks),
                )
            }
            is NavEvent.PickupChanged -> context.getString(UiR.string.nav_pickup_changed_title, event.station) to
                context.getString(UiR.string.nav_pickup_changed, event.previous, res.getQuantityString(UiR.plurals.nav_bikes_left, event.bikes, event.bikes))
            is NavEvent.LowBikes -> if (event.outOfService) {
                context.getString(UiR.string.nav_dock_closed_title, event.station) to
                    context.getString(if (event.searched) UiR.string.nav_pickup_none else UiR.string.nav_pickup_closed_no_smart)
            } else {
                context.getString(UiR.string.nav_pickup_low_title, event.station) to context.getString(
                    if (event.searched) UiR.string.nav_pickup_low_none else UiR.string.nav_pickup_low_no_smart,
                    res.getQuantityString(UiR.plurals.nav_bikes_left, event.bikes, event.bikes),
                )
            }
            else -> "" to ""
        }
    }

    /** Título y texto del aviso del cronómetro (notificación y aviso en el mapa). */
    fun biziWarning(context: Context, warning: BiziFare.Warning): Pair<String, String> {
        val added = BiziFare.format(warning.addedCents)
        val total = BiziFare.format(warning.totalCents)
        val late = warning.band >= 2
        return when {
            warning.soon && warning.endsFree -> context.getString(UiR.string.bizi_warn_free_soon_title) to
                context.getString(UiR.string.bizi_warn_free_soon, BiziFare.WARN_BEFORE_MINUTES, added)
            warning.soon && late -> context.getString(UiR.string.bizi_warn_soon_title, BiziFare.WARN_BEFORE_MINUTES) to
                context.getString(UiR.string.bizi_warn_late_soon, added)
            warning.soon -> context.getString(UiR.string.bizi_warn_soon_title, BiziFare.WARN_BEFORE_MINUTES) to
                context.getString(UiR.string.bizi_warn_soon, added)
            warning.endsFree -> context.getString(UiR.string.bizi_warn_free_over_title) to
                context.getString(UiR.string.bizi_warn_free_over, added)
            late -> context.getString(UiR.string.bizi_warn_late_title) to
                context.getString(UiR.string.bizi_warn_late, added, total)
            else -> context.getString(UiR.string.bizi_warn_now_title, total) to
                context.getString(UiR.string.bizi_warn_now, added)
        }
    }
}
