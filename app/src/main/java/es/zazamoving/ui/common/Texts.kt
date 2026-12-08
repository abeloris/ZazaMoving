package es.zazamoving.ui.common

import android.content.Context
import es.zazamoving.R
import es.zazamoving.core.DataError
import es.zazamoving.core.NoLiveTimesReason
import es.zazamoving.core.net.Feature
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.TramDirection
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode
import kotlin.math.roundToInt

/** Única capa que convierte errores y datos en frases. */
object Texts {

    fun error(context: Context, error: DataError): String = context.getString(
        when (error) {
            DataError.Offline -> R.string.error_offline
            DataError.Timeout -> R.string.error_timeout
            is DataError.ServerRefused -> R.string.error_server
            is DataError.UpstreamUnavailable -> R.string.error_upstream
            is DataError.MalformedResponse -> R.string.error_malformed
            is DataError.LocalStorageFailure -> R.string.error_storage
            DataError.EmptyResponse -> R.string.error_empty
            is DataError.NoLiveTimes -> when (error.reason) {
                NoLiveTimesReason.NOT_PUBLISHED -> R.string.error_no_live_times
                NoLiveTimesReason.RURAL_BUS -> R.string.error_rural_bus
            }
        },
    )

    /** "a", "a y b", "a, b y c". */
    fun joinNames(context: Context, names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> context.getString(R.string.list_and, names.dropLast(1).joinToString(", "), names.last())
    }

    fun modeName(context: Context, mode: TransportMode): String = context.getString(
        when (mode) {
            TransportMode.BIZI -> R.string.mode_bizi
            TransportMode.BUS -> R.string.mode_bus
            TransportMode.TRAM -> R.string.mode_tram
        },
    )

    fun featureName(context: Context, feature: Feature): String = context.getString(
        when (feature) {
            Feature.BIZI -> R.string.feature_bizi
            Feature.BUS_TIMES -> R.string.feature_bus_times
            Feature.TRAM -> R.string.feature_tram
            Feature.BUS_STOPS -> R.string.feature_bus_stops
            Feature.BUS_LINES -> R.string.feature_bus_lines
            Feature.BUS_ALERTS -> R.string.feature_bus_alerts
            Feature.ROUTES -> R.string.feature_routes
            Feature.SEARCH -> R.string.feature_search
            Feature.PLACE_INFO -> R.string.feature_place_info
        },
    )

    fun capitalised(text: String): String = text.replaceFirstChar { it.titlecase() }

    /** Píldora con un fallo a medias, corta para no tapar los filtros: "Sin tranvía". */
    fun partialShort(context: Context, failed: Set<TransportMode>): String =
        context.getString(R.string.partial_short, joinNames(context, TransportMode.entries.filter { it in failed }.map { modeName(context, it).lowercase() }))

    /**
     * La explicación sin tecnicismos de un fallo a medias: qué no llega, que
     * no es culpa del móvil, y qué sigue funcionando.
     */
    fun partialExplain(context: Context, failed: Set<TransportMode>): String {
        val down = joinNames(context, TransportMode.entries.filter { it in failed }.map { modeName(context, it) })
        val ok = TransportMode.entries.filter { it !in failed }.map { modeName(context, it) }
        return context.getString(
            if (ok.size == 1) R.string.partial_explain_one_ok else R.string.partial_explain,
            down,
            joinNames(context, ok),
        )
    }

    /** Una o dos palabras, para donde no cabe una frase (la píldora del mapa). */
    fun shortError(context: Context, error: DataError): String = context.getString(
        when (error) {
            DataError.Offline -> R.string.error_short_offline
            DataError.Timeout -> R.string.error_short_timeout
            is DataError.NoLiveTimes -> R.string.error_short_no_times
            DataError.EmptyResponse -> R.string.error_short_empty
            else -> R.string.error_short_other
        },
    )

    fun distance(context: Context, meters: Double?): String? = when {
        meters == null -> null
        meters < 1_000 -> context.getString(R.string.distance_m, (meters / 10).roundToInt() * 10)
        else -> context.getString(R.string.distance_km, meters / 1_000)
    }

    fun estimate(context: Context, estimate: ArrivalEstimate): String = when (estimate) {
        ArrivalEstimate.AtStop -> context.getString(R.string.arrival_at_stop)
        is ArrivalEstimate.InMinutes ->
            if (estimate.minutes <= 0) {
                context.getString(R.string.arrival_at_stop)
            } else {
                context.resources.getQuantityString(R.plurals.minutes, estimate.minutes, estimate.minutes)
            }
        is ArrivalEstimate.NoEstimate -> context.getString(R.string.arrival_no_estimate)
    }

    /** Línea secundaria de una parada en listas: bicis/anclajes o líneas. */
    fun summary(context: Context, stop: Stop): String = when (stop) {
        is BiziStation ->
            if (stop.inService) {
                biziCounts(context, stop, docksFirst = false)
            } else {
                context.getString(R.string.bizi_out_of_service)
            }
        is BusStop -> context.getString(R.string.bus_summary, stop.number, stop.lines.joinToString(" · "))
        is TramStop -> tram(context, stop)
    }

    /** "5 bicis · 1 anclaje libre", o al revés si lo que importa son los anclajes (llevo una Bizi). */
    fun biziCounts(context: Context, stop: BiziStation, docksFirst: Boolean): String {
        val res = context.resources
        val bikes = res.getQuantityString(R.plurals.bizi_bikes, stop.bikesAvailable, stop.bikesAvailable)
        val docks = res.getQuantityString(R.plurals.bizi_free_docks, stop.docksAvailable, stop.docksAvailable)
        return if (docksFirst) "$docks · $bikes" else "$bikes · $docks"
    }

    /**
     * Con los próximos tranvías leídos: "→ Mago de Oz · ahora y 9 min". Cabe en
     * una línea de lista; el modo ya lo dice el icono.
     */
    fun tramWithTimes(context: Context, stop: TramStop, arrivals: StopArrivals): String {
        val times = arrivals.sorted().mapNotNull { arrival ->
            when (val estimate = arrival.estimate) {
                ArrivalEstimate.AtStop -> context.getString(R.string.tram_now)
                is ArrivalEstimate.InMinutes ->
                    if (estimate.minutes <= 0) context.getString(R.string.tram_now) else context.getString(R.string.tram_minutes, estimate.minutes)
                is ArrivalEstimate.NoEstimate -> null
            }
        }.take(2)
        if (times.isEmpty()) return tram(context, stop)
        val towards = when (stop.direction) {
            TramDirection.MAGO_DE_OZ -> context.getString(R.string.tram_to_mago_de_oz)
            TramDirection.AVENIDA_ACADEMIA -> context.getString(R.string.tram_to_academia)
            null -> null
        }
        val joined = times.joinToString(context.getString(R.string.tram_times_join))
            .let { if (arrivals.source.isSchedule) context.getString(R.string.tram_times_scheduled, it) else it }
        return towards?.let { context.getString(R.string.tram_next_direction, it, joined) } ?: joined
    }

    /** "Tranvía · L1 → Mago de Oz": sin el sentido, los dos andenes de una parada se ven iguales. */
    fun tram(context: Context, stop: TramStop): String {
        val lines = stop.lines.joinToString(" · ")
        val towards = when (stop.direction) {
            TramDirection.MAGO_DE_OZ -> context.getString(R.string.tram_to_mago_de_oz)
            TramDirection.AVENIDA_ACADEMIA -> context.getString(R.string.tram_to_academia)
            null -> null
        }
        val withDirection = towards?.let { context.getString(R.string.tram_summary_direction, lines, it) } ?: lines
        return context.getString(R.string.tram_summary, withDirection)
    }
}
