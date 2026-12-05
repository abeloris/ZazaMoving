package es.zazamoving.ui.journey

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import es.zazamoving.R
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.databinding.ItemLegBinding
import es.zazamoving.ui.common.Texts
import java.util.Date
import kotlin.math.roundToInt

/** Cómo se pinta un viaje: chips de tramos, tramos en detalle y textos. Compartido por la lista y el mapa. */
object JourneyViews {

    @ColorRes
    fun color(mode: LegMode): Int = when (mode) {
        LegMode.WALK -> R.color.leg_walk
        LegMode.BIZI -> R.color.mode_bizi
        LegMode.BUS -> R.color.mode_bus
        LegMode.TRAM -> R.color.mode_tram
        LegMode.OTHER -> R.color.leg_walk
    }

    @DrawableRes
    fun icon(mode: LegMode): Int = when (mode) {
        LegMode.WALK -> R.drawable.ic_walk
        LegMode.BIZI -> R.drawable.ic_bike
        LegMode.BUS, LegMode.OTHER -> R.drawable.ic_bus
        LegMode.TRAM -> R.drawable.ic_tram
    }

    fun time(context: Context, millis: Long): String = DateFormat.getTimeFormat(context).format(Date(millis))

    fun duration(context: Context, millis: Long): String {
        val minutes = (millis / 60_000.0).roundToInt().coerceAtLeast(1)
        return if (minutes < 60) {
            context.resources.getQuantityString(R.plurals.minutes, minutes, minutes)
        } else {
            context.getString(R.string.duration_hours, minutes / 60, minutes % 60)
        }
    }

    fun times(context: Context, journey: Journey): String =
        context.getString(R.string.journey_times, time(context, journey.startMillis), time(context, journey.endMillis))

    /** Una línea de contexto bajo los chips: bicis en la estación de salida, o minutos andando. */
    fun summary(context: Context, journey: Journey, bizi: Map<String, BiziStation>): String {
        val parts = mutableListOf<String>()
        journey.legs.firstOrNull { it.mode == LegMode.BIZI }?.let { ride ->
            val start = ride.from.biziNumber?.let { bizi[it] }
            val end = ride.to.biziNumber?.let { bizi[it] }
            if (start != null && end != null) parts += biziLive(context, start, end)
        }
        if (journey.walkingMillis > 0) parts += context.getString(R.string.journey_walk_total, duration(context, journey.walkingMillis))
        journey.legs.firstOrNull { it.mode == LegMode.BUS && (it.realTime || it.estimated) }?.let { bus ->
            parts += context.getString(if (bus.realTime) R.string.journey_bus_live else R.string.journey_bus_estimated)
        }
        return parts.joinToString(" · ")
    }

    /** Un chip por tramo: icono del modo y la línea o los minutos. */
    fun fillChips(group: ChipGroup, journey: Journey) {
        group.removeAllViews()
        val context = group.context
        journey.legs.forEach { leg ->
            val chip = Chip(context).apply {
                isClickable = false
                isCheckable = false
                isFocusable = false
                setEnsureMinTouchTargetSize(false)
                chipMinHeight = resources.displayMetrics.density * 28
                setChipIconResource(icon(leg.mode))
                text = leg.line ?: duration(context, leg.durationMillis)
                val modeColor = ColorStateList.valueOf(ContextCompat.getColor(context, color(leg.mode)))
                if (leg.line == null) {
                    chipIconTint = modeColor
                } else {
                    // Las líneas, rellenas del color de su modo.
                    chipBackgroundColor = modeColor
                    chipIconTint = ColorStateList.valueOf(Color.WHITE)
                    setTextColor(Color.WHITE)
                    chipStrokeWidth = 0f
                }
            }
            group.addView(chip)
        }
    }

    /** Los tramos uno a uno, con horas, paradas y disponibilidad Bizi en directo. */
    fun fillLegs(container: LinearLayout, journey: Journey, bizi: Map<String, BiziStation>, destination: String) {
        container.removeAllViews()
        val context = container.context
        val inflater = LayoutInflater.from(context)
        journey.legs.forEachIndexed { index, leg ->
            val row = ItemLegBinding.inflate(inflater, container, true)
            row.time.text = time(context, leg.startMillis)
            row.badge.setImageResource(icon(leg.mode))
            val legColor = ContextCompat.getColor(context, color(leg.mode))
            row.badge.imageTintList = ColorStateList.valueOf(Color.WHITE)
            row.badge.backgroundTintList = ColorStateList.valueOf(legColor)
            val isLast = index == journey.legs.lastIndex
            row.title.text = title(context, leg, isLast, destination)
            val detail = detail(context, leg, bizi)
            row.detail.text = detail
            row.detail.isVisible = detail.isNotEmpty()
        }
    }

    private fun title(context: Context, leg: Leg, isLast: Boolean, destination: String): String = when (leg.mode) {
        LegMode.WALK ->
            if (isLast) {
                context.getString(R.string.leg_walk, destination.ifEmpty { context.getString(R.string.route_destination) })
            } else {
                context.getString(R.string.leg_walk, leg.to.name)
            }
        LegMode.BIZI -> context.getString(R.string.leg_bizi, leg.from.name, leg.to.name)
        else -> context.getString(
            R.string.leg_transit,
            context.getString(if (leg.mode == LegMode.TRAM) R.string.mode_tram else R.string.mode_bus),
            leg.line.orEmpty(),
            leg.headsign.orEmpty(),
        )
    }

    private fun detail(context: Context, leg: Leg, bizi: Map<String, BiziStation>): String {
        val minutes = duration(context, leg.durationMillis)
        return when (leg.mode) {
            LegMode.WALK -> listOfNotNull(minutes, Texts.distance(context, leg.distanceMeters)).joinToString(" · ")
            LegMode.BIZI -> {
                val start = leg.from.biziNumber?.let { bizi[it] }
                val end = leg.to.biziNumber?.let { bizi[it] }
                val live = if (start != null && end != null) biziLive(context, start, end) else null
                listOfNotNull(minutes, live).joinToString(" · ")
            }
            else -> {
                val count = leg.intermediateStops + 1
                listOfNotNull(
                    minutes,
                    context.resources.getQuantityString(R.plurals.leg_stops, count, count),
                    context.getString(R.string.leg_transit_detail, leg.from.name, leg.to.name),
                    context.getString(R.string.leg_realtime).takeIf { leg.realTime },
                    context.getString(R.string.leg_estimated).takeIf { leg.estimated },
                ).joinToString(" · ")
            }
        }
    }

    /** Bicis en la estación de salida y anclajes libres en la de llegada, en directo. */
    private fun biziLive(context: Context, start: BiziStation, end: BiziStation): String =
        context.resources.getQuantityString(R.plurals.leg_bizi_bikes, start.bikesAvailable, start.bikesAvailable) +
            " · " + context.resources.getQuantityString(R.plurals.leg_bizi_docks, end.docksAvailable, end.docksAvailable)
}
