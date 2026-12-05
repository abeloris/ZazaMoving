package es.zazamoving.ui.map

import android.content.res.ColorStateList
import android.view.animation.OvershootInterpolator
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.floatingactionbutton.FloatingActionButton
import es.zazamoving.R
import com.google.android.material.R as MR

/**
 * El botón de brújula del mapa. Normal: fondo neutro y aguja que apunta al
 * norte (gira sólo la aguja, un RotateDrawable, no el botón con su sombra).
 * Orientado con el móvil: fondo del color del tema y flecha de navegación,
 * con un pequeño rebote al cambiar.
 */
class CompassButton(private val button: FloatingActionButton) {
    /** Lo último pintado, para no rehacer icono y colores en cada movimiento del mapa. */
    private var renderedHeading: Boolean? = null

    fun render(headingMode: Boolean, bearing: Double, rotated: Boolean) {
        if (renderedHeading != headingMode) {
            val animate = renderedHeading != null
            renderedHeading = headingMode
            if (headingMode) {
                button.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(button, MR.attr.colorPrimaryContainer))
                button.setImageResource(R.drawable.ic_navigation)
                button.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(button, MR.attr.colorOnPrimaryContainer))
            } else {
                button.backgroundTintList = ContextCompat.getColorStateList(button.context, R.color.map_control)
                button.setImageResource(R.drawable.compass_needle)
                button.imageTintList = null
            }
            if (animate) {
                button.scaleX = 0.85f
                button.scaleY = 0.85f
                button.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(OvershootInterpolator(2f)).start()
            }
        }
        val label = button.context.getString(if (headingMode || rotated) R.string.map_north_up else R.string.map_follow_heading)
        if (button.contentDescription != label) {
            button.contentDescription = label
            TooltipCompat.setTooltipText(button, label)
        }
        // Nivel 0–10000 = 0–360°: la aguja señala el norte de la pantalla.
        if (!headingMode) button.drawable?.level = (((-bearing % 360) + 360) % 360 / 360 * 10_000).toInt()
    }
}
