package es.zazamoving.core.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.theme.ZazaTheme
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.transport.BiziStation
import java.util.Date
import kotlin.math.roundToInt
import es.zazamoving.core.designsystem.R as DR

/** Color de cada tramo: el de su modo, y gris andando. */
@Composable
fun LegMode.color(): Color = when (this) {
    LegMode.WALK, LegMode.OTHER -> ZazaTheme.colors.walk
    LegMode.BIZI -> ZazaTheme.colors.bizi
    LegMode.BUS -> ZazaTheme.colors.bus
    LegMode.TRAM -> ZazaTheme.colors.tram
}

@get:DrawableRes
val LegMode.icon: Int
    get() = when (this) {
        LegMode.WALK -> DR.drawable.ic_walk
        LegMode.BIZI -> DR.drawable.ic_bike
        LegMode.BUS, LegMode.OTHER -> DR.drawable.ic_bus
        LegMode.TRAM -> DR.drawable.ic_tram
    }

/** Los textos de un viaje: horas, duraciones, tramos. Compartidos por Cómo llegar, el mapa y la navegación. */
object JourneyTexts {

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

    /** Una línea de contexto bajo los tramos: bicis en la estación de salida, minutos andando, si el bus va en directo. */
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

    fun legTitle(context: Context, leg: Leg, isLast: Boolean, destination: String): String = when (leg.mode) {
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

    fun legDetail(context: Context, leg: Leg, bizi: Map<String, BiziStation>): String {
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

/** Un chip por tramo: icono del modo y la línea (rellena de su color) o los minutos. */
@Composable
fun LegChips(journey: Journey, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        journey.legs.forEach { leg ->
            val color = leg.mode.color()
            val line = leg.line
            val shape = RoundedCornerShape(8.dp)
            val chip = if (line != null) {
                Modifier.background(color, shape)
            } else {
                Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = chip
                    .heightIn(min = 28.dp)
                    .padding(start = 6.dp, end = 8.dp),
            ) {
                Icon(painterResource(leg.mode.icon), contentDescription = null, tint = if (line != null) Color.White else color, modifier = Modifier.size(18.dp))
                Text(
                    line ?: JourneyTexts.duration(context, leg.durationMillis),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (line != null) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

/** Los tramos uno a uno: hora, insignia del modo, qué hacer y el detalle. */
@Composable
fun LegList(journey: Journey, bizi: Map<String, BiziStation>, destination: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        journey.legs.forEachIndexed { index, leg ->
            Row {
                Text(
                    JourneyTexts.time(context, leg.startMillis),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(width = 52.dp, height = 24.dp),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .background(leg.mode.color(), CircleShape),
                ) {
                    Icon(painterResource(leg.mode.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(JourneyTexts.legTitle(context, leg, index == journey.legs.lastIndex, destination), style = MaterialTheme.typography.bodyLarge)
                    val detail = JourneyTexts.legDetail(context, leg, bizi)
                    if (detail.isNotEmpty()) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
