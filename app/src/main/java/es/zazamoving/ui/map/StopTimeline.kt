package es.zazamoving.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.transition.Fade
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.journey.JourneyViews
import com.google.android.material.R as MR

/**
 * Las paradas del bus o tranvía en la navegación, como en la pantalla de
 * dentro del vehículo: una línea del color del modo con un punto por parada.
 * La anterior, apagada; la próxima, destacada; unas pocas más; las que faltan
 * en medio, resumidas con la línea discontinua; y la de bajada, como destino.
 * Esperando, la primera es la de subida.
 *
 * Sólo se rehace cuando cambian las paradas (no en cada lectura del GPS), con
 * un fundido corto: antes la lista de texto se borraba y volvía a salir.
 */
object StopTimeline {
    /** Paradas normales que se enseñan tras la próxima, antes de resumir. */
    private const val FOLLOWING = 2

    private enum class Dot { PASSED, NEXT, NORMAL, ALIGHT, NONE }

    private data class Row(val name: String, val caption: String?, val dot: Dot, val dashedAbove: Boolean)

    fun render(list: LinearLayout, leg: Leg?, now: NavProgress) {
        val stops = now.upcomingStops
        val show = leg != null && stops.isNotEmpty() && (now.phase == NavPhase.RIDING || now.phase == NavPhase.WAITING)
        list.isVisible = show
        if (!show || leg == null) {
            list.tag = null
            return
        }
        val rows = rows(list.context, leg, now)
        val key = rows to leg.mode
        if (list.tag == key) return
        if (list.tag != null) TransitionManager.beginDelayedTransition(list, Fade().setDuration(180))
        list.tag = key
        list.removeAllViews()
        val color = ContextCompat.getColor(list.context, JourneyViews.color(leg.mode))
        rows.forEachIndexed { index, row ->
            list.addView(rowView(list.context, row, color, first = index == 0, last = index == rows.lastIndex, nextDashed = rows.getOrNull(index + 1)?.dashedAbove == true))
        }
    }

    private fun rows(context: Context, leg: Leg, now: NavProgress): List<Row> {
        val stops = now.upcomingStops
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
            return rows
        }
        val middle = stops.dropLast(1)
        // Montado, la primera es la próxima; esperando, la próxima es la de subida (ya puesta).
        val shown = middle.take(if (riding) 1 + FOLLOWING else FOLLOWING + 1)
        shown.forEachIndexed { index, stop ->
            val next = riding && index == 0
            rows += Row(stop.name, if (next) context.getString(R.string.nav_caption_next) else null, if (next) Dot.NEXT else Dot.NORMAL, false)
        }
        val hidden = middle.size - shown.size
        if (hidden > 0) rows += Row(context.resources.getQuantityString(R.plurals.nav_more_stops, hidden, hidden), null, Dot.NONE, true)
        rows += Row(alight.name, getOffIn(context, stops.size), Dot.ALIGHT, hidden > 0)
        return rows
    }

    private fun getOffIn(context: Context, stops: Int) = context.resources.getQuantityString(R.plurals.nav_caption_get_off, stops, stops)

    /** La parada que se acaba de pasar: la de antes de [next] en el recorrido del tramo. */
    private fun previous(leg: Leg, next: LegPlace): LegPlace? {
        val all = listOf(leg.from) + leg.stops + listOf(leg.to)
        val index = all.indexOfFirst { it.name == next.name && it.position.distanceTo(next.position) < 60.0 }
        return if (index > 0) all[index - 1] else null
    }

    private fun rowView(context: Context, row: Row, color: Int, first: Boolean, last: Boolean, nextDashed: Boolean): View {
        val onSurface = MaterialColors.getColor(context, MR.attr.colorOnSurface, 0)
        val muted = MaterialColors.getColor(context, MR.attr.colorOnSurfaceVariant, 0)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(3f), 0, context.dp(3f))
        }
        val name = TextView(context).apply {
            text = row.name
            setTextAppearance(if (row.dot == Dot.NONE) MR.style.TextAppearance_Material3_BodySmall else MR.style.TextAppearance_Material3_BodyLarge)
            setTextColor(if (row.dot == Dot.PASSED || row.dot == Dot.NONE) muted else onSurface)
            if (row.dot == Dot.NEXT || row.dot == Dot.ALIGHT) setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
        }
        column.addView(name)
        row.caption?.let { caption ->
            column.addView(
                TextView(context).apply {
                    text = caption
                    setTextAppearance(MR.style.TextAppearance_Material3_LabelMedium)
                    setTextColor(if (row.dot == Dot.PASSED) muted else color)
                },
            )
        }
        val rail = RailView(context, row.dot, color, MaterialColors.getColor(context, MR.attr.colorOutlineVariant, 0),
            MaterialColors.getColor(context, MR.attr.colorSurfaceContainerLowest, 0)).apply {
            lineAbove = !first
            lineBelow = !last
            dashedAbove = row.dashedAbove
            dashedBelow = nextDashed || row.dot == Dot.NONE
            anchor = name
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(rail, LinearLayout.LayoutParams(context.dp(28f), LinearLayout.LayoutParams.MATCH_PARENT))
            addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(8f) })
            contentDescription = listOfNotNull(row.caption, row.name).joinToString(": ")
        }
    }

    /** La línea y el punto de una fila; el punto, a la altura de la primera línea del nombre ([anchor]). */
    private class RailView(context: Context, private val dot: Dot, private val color: Int, private val passed: Int, private val surface: Int) : View(context) {
        var lineAbove = true
        var lineBelow = true
        var dashedAbove = false
        var dashedBelow = false
        var anchor: TextView? = null

        private val density = resources.displayMetrics.density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 4f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val dash = DashPathEffect(floatArrayOf(2f * density, 5f * density), 0f)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val text = anchor
            val parentColumn = text?.parent as? View
            val y = if (text != null && parentColumn != null && text.lineCount > 0) {
                parentColumn.top + text.top + text.paddingTop + (text.layout.getLineTop(0) + text.layout.getLineBottom(0)) / 2f
            } else {
                height / 2f
            }
            fun segment(from: Float, to: Float, dashed: Boolean, segmentColor: Int) {
                line.color = segmentColor
                line.pathEffect = if (dashed) dash else null
                line.strokeCap = if (dashed) Paint.Cap.ROUND else Paint.Cap.BUTT
                canvas.drawLine(x, from, x, to, line)
            }
            if (lineAbove) segment(0f, y, dashedAbove, if (dot == Dot.PASSED) passed else color)
            if (lineBelow) segment(y, height.toFloat(), dashedBelow, color)
            when (dot) {
                Dot.PASSED -> {
                    fill.color = passed
                    canvas.drawCircle(x, y, 5f * density, fill)
                    fill.color = surface
                    canvas.drawCircle(x, y, 2.6f * density, fill)
                }
                Dot.NORMAL -> {
                    fill.color = surface
                    canvas.drawCircle(x, y, 5f * density, fill)
                    fill.color = color
                    canvas.drawCircle(x, y, 5f * density, fill.apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density })
                    fill.style = Paint.Style.FILL
                }
                Dot.NEXT -> {
                    fill.color = surface
                    canvas.drawCircle(x, y, 9.5f * density, fill)
                    fill.color = color
                    canvas.drawCircle(x, y, 7.5f * density, fill)
                    fill.color = surface
                    canvas.drawCircle(x, y, 2.8f * density, fill)
                }
                Dot.ALIGHT -> {
                    fill.color = color
                    canvas.drawCircle(x, y, 10f * density, fill)
                    fill.color = surface
                    canvas.drawCircle(x, y, 6.5f * density, fill)
                    fill.color = color
                    canvas.drawCircle(x, y, 3.8f * density, fill)
                }
                Dot.NONE -> Unit
            }
        }
    }
}
