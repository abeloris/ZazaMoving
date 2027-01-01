package es.zazamoving.feature.map

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.ui.R

/** Las paradas del bus o tranvía navegando; cambia solo si cambian las paradas. */
@Immutable
data class Timeline(val rows: List<Row>) {
    enum class Dot { PASSED, NEXT, NORMAL, ALIGHT, NONE }

    data class Row(val name: String, val caption: String?, val dot: Dot, val dashedAbove: Boolean)

    companion object {
        /** Paradas normales que se enseñan tras la próxima, antes de resumir. */
        private const val FOLLOWING = 2

        /**
         * Como la pantalla del vehículo: anterior apagada, próxima destacada, unas pocas más
         * y la bajada como destino; esperando, la de subida primero. Null si no toca.
         */
        fun of(context: Context, leg: Leg?, now: NavProgress): Timeline? {
            val stops = now.upcomingStops
            val show = leg != null && stops.isNotEmpty() && (now.phase == NavPhase.RIDING || now.phase == NavPhase.WAITING)
            if (!show) return null
            val alight = stops.last()
            val rows = ArrayList<Row>()
            if (now.phase == NavPhase.WAITING) {
                rows += Row(leg.from.name, context.getString(R.string.nav_caption_board), Dot.NEXT, false)
            } else {
                previous(leg, stops.first())?.let { rows += Row(it.name, context.getString(R.string.nav_caption_previous), Dot.PASSED, false) }
            }
            val riding = now.phase == NavPhase.RIDING
            if (stops.size == 1) {
                val caption = if (riding) context.getString(R.string.nav_caption_get_off_next) else getOffIn(context, 1)
                rows += Row(alight.name, caption, Dot.ALIGHT, false)
                return Timeline(rows)
            }
            val middle = stops.dropLast(1)
            // Montado, la primera es la próxima; esperando, la próxima es la de subida (ya puesta).
            val shown = middle.take(FOLLOWING + 1)
            shown.forEachIndexed { index, stop ->
                val next = riding && index == 0
                rows += Row(stop.name, if (next) context.getString(R.string.nav_caption_next) else null, if (next) Dot.NEXT else Dot.NORMAL, false)
            }
            val hidden = middle.size - shown.size
            if (hidden > 0) rows += Row(context.resources.getQuantityString(R.plurals.nav_more_stops, hidden, hidden), null, Dot.NONE, true)
            rows += Row(alight.name, getOffIn(context, stops.size), Dot.ALIGHT, hidden > 0)
            return Timeline(rows)
        }

        private fun getOffIn(context: Context, stops: Int) = context.resources.getQuantityString(R.plurals.nav_caption_get_off, stops, stops)

        /** La parada que se acaba de pasar: la de antes de [next] en el recorrido del tramo. */
        private fun previous(leg: Leg, next: LegPlace): LegPlace? {
            val all = listOf(leg.from) + leg.stops + listOf(leg.to)
            val index = all.indexOfFirst { it.name == next.name && it.position.distanceTo(next.position) < 60.0 }
            return if (index > 0) all[index - 1] else null
        }
    }
}

@Composable
fun StopTimeline(timeline: Timeline, color: Color, modifier: Modifier = Modifier) {
    Crossfade(timeline, modifier, label = "stops") { shown ->
        Column {
            shown.rows.forEachIndexed { index, row ->
                TimelineRow(
                    row,
                    color,
                    first = index == 0,
                    last = index == shown.rows.lastIndex,
                    nextDashed = shown.rows.getOrNull(index + 1)?.dashedAbove == true,
                )
            }
        }
    }
}

@Composable
private fun TimelineRow(row: Timeline.Row, color: Color, first: Boolean, last: Boolean, nextDashed: Boolean) {
    val colors = MaterialTheme.colorScheme
    val muted = row.dot == Timeline.Dot.PASSED || row.dot == Timeline.Dot.NONE
    val strong = row.dot == Timeline.Dot.NEXT || row.dot == Timeline.Dot.ALIGHT
    val nameStyle = if (row.dot == Timeline.Dot.NONE) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge
    val description = listOfNotNull(row.caption, row.name).joinToString(": ")
    Row(
        Modifier
            .height(IntrinsicSize.Min)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        // El punto, a la altura de la primera línea del nombre.
        val dotY = 3.dp + with(androidx.compose.ui.platform.LocalDensity.current) { nameStyle.lineHeight.toDp() } / 2
        Canvas(
            Modifier
                .width(28.dp)
                .fillMaxHeight(),
        ) {
            val x = size.width / 2
            val y = dotY.toPx()
            val passed = colors.outlineVariant
            val surface = colors.surfaceContainerLow
            fun segment(from: Float, to: Float, dashed: Boolean, segmentColor: Color) = drawLine(
                segmentColor,
                Offset(x, from),
                Offset(x, to),
                strokeWidth = 4.dp.toPx(),
                cap = if (dashed) StrokeCap.Round else StrokeCap.Butt,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx())) else null,
            )
            if (!first) segment(0f, y, row.dashedAbove, if (row.dot == Timeline.Dot.PASSED) passed else color)
            if (!last) segment(y, size.height, nextDashed || row.dot == Timeline.Dot.NONE, color)
            dot(row.dot, Offset(x, y), color, passed, surface)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 8.dp, top = 3.dp, bottom = 3.dp),
        ) {
            Text(
                row.name,
                style = nameStyle,
                fontWeight = if (strong) FontWeight.Bold else null,
                color = if (muted) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 2,
            )
            row.caption?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = if (row.dot == Timeline.Dot.PASSED) colors.onSurfaceVariant else color)
            }
        }
    }
}

private fun DrawScope.dot(dot: Timeline.Dot, at: Offset, color: Color, passed: Color, surface: Color) {
    fun circle(c: Color, r: Float) = drawCircle(c, r.dp.toPx(), at)
    when (dot) {
        Timeline.Dot.PASSED -> {
            circle(passed, 5f)
            circle(surface, 2.6f)
        }
        Timeline.Dot.NORMAL -> {
            circle(surface, 5f)
            drawCircle(color, 5.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
        }
        Timeline.Dot.NEXT -> {
            circle(surface, 9.5f)
            circle(color, 7.5f)
            circle(surface, 2.8f)
        }
        Timeline.Dot.ALIGHT -> {
            circle(color, 10f)
            circle(surface, 6.5f)
            circle(color, 3.8f)
        }
        Timeline.Dot.NONE -> Unit
    }
}
