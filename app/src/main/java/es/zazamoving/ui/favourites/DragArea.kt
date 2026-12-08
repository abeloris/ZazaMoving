package es.zazamoving.ui.favourites

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors

/**
 * Zona de arrastre de un adaptador dentro de un ConcatAdapter: marco discontinuo
 * mientras [active] y [clamp] para que la fila no salga de sus filas 0..[lastIndex].
 */
class DragArea(
    private val adapter: RecyclerView.Adapter<*>,
    list: RecyclerView,
    private val lastIndex: () -> Int,
    private val active: () -> Boolean,
) : RecyclerView.ItemDecoration() {

    private val density = list.resources.displayMetrics.density
    private val primary = MaterialColors.getColor(list, androidx.appcompat.R.attr.colorPrimary)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = primary
        pathEffect = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ColorUtils.setAlphaComponent(primary, 0x14)
    }

    /**
     * De la primera fila a la última, sin contar el desplazamiento de la arrastrada.
     * Un extremo fuera de la pantalla queda abierto (infinito).
     */
    fun zone(list: RecyclerView): RectF? {
        val last = lastIndex()
        if (last < 0) return null
        var left = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var top = Float.NEGATIVE_INFINITY
        var bottom = Float.POSITIVE_INFINITY
        var any = false
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val holder = list.getChildViewHolder(child)
            if (holder.bindingAdapter !== adapter) continue
            val position = holder.bindingAdapterPosition
            if (position !in 0..last) continue
            any = true
            left = minOf(left, child.left.toFloat())
            right = maxOf(right, child.right.toFloat())
            if (position == 0) top = child.top.toFloat()
            if (position == last) bottom = child.bottom.toFloat()
        }
        return if (any) RectF(left, top, right, bottom) else null
    }

    /** [dY] de la fila de [holder], frenado en los bordes de la zona. */
    fun clamp(list: RecyclerView, holder: RecyclerView.ViewHolder, dY: Float): Float {
        val zone = zone(list) ?: return dY
        val view = holder.itemView
        val min = zone.top - view.top
        val max = zone.bottom - view.bottom
        return if (min <= max) dY.coerceIn(min, max) else dY
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (!active()) return
        val zone = zone(parent) ?: return
        val outset = 6 * density
        // Un lado abierto (fuera de la pantalla) se dibuja hasta un poco más allá del borde.
        val rect = RectF(
            zone.left - outset,
            if (zone.top.isInfinite()) -outset * 4 else zone.top - outset,
            zone.right + outset,
            if (zone.bottom.isInfinite()) parent.height + outset * 4 else zone.bottom + outset,
        )
        val radius = 26 * density
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.drawRoundRect(rect, radius, radius, stroke)
    }
}
