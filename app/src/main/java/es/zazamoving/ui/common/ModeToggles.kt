package es.zazamoving.ui.common

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.transport.TransportMode
import com.google.android.material.R as MR

/**
 * Bizi / Bus / Tranvía en un grupo de botones conectados (Material 3
 * Expressive) para enseñar u ocultar cada modo. Activo, el botón se rellena
 * del color del modo con icono y texto en blanco (como en el mapa; esos
 * colores están elegidos para que el blanco se lea en claro y en oscuro).
 * Inactivo, el fondo neutro de la app con el icono en el color del modo.
 */
class ModeToggles(
    private val group: MaterialButtonToggleGroup,
    private val onChange: (TransportMode, Boolean) -> Unit,
) {
    private var rendering = false

    private val buttons: Map<TransportMode, MaterialButton> = TransportMode.entries.associateWith { mode ->
        val context = group.context
        val button = LayoutInflater.from(context).inflate(R.layout.item_mode_toggle, group, false) as MaterialButton
        button.id = ID_BASE + mode.ordinal
        button.text = context.getString(ModeStyle.label(mode))
        button.setIconResource(ModeStyle.icon(mode))
        val color = ContextCompat.getColor(context, ModeStyle.color(mode))
        val neutral = MaterialColors.getColor(group, MR.attr.colorSurfaceContainerHigh)
        val onNeutral = MaterialColors.getColor(group, MR.attr.colorOnSurfaceVariant)
        val checked = intArrayOf(android.R.attr.state_checked)
        button.backgroundTintList = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(color, neutral))
        button.setTextColor(ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(Color.WHITE, onNeutral)))
        button.iconTint = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(Color.WHITE, color))
        group.addView(button)
        button
    }

    init {
        group.isSingleSelection = false
        group.isSelectionRequired = false
        group.addOnButtonCheckedListener { _, id, isChecked ->
            if (rendering) return@addOnButtonCheckedListener
            val mode = TransportMode.entries.getOrNull(id - ID_BASE) ?: return@addOnButtonCheckedListener
            onChange(mode, isChecked)
        }
    }

    fun render(visible: Set<TransportMode>) {
        rendering = true
        buttons.forEach { (mode, button) ->
            val checked = mode in visible
            if (button.isChecked != checked) button.isChecked = checked
        }
        rendering = false
    }

    private companion object {
        /** Ids propios de los botones (el grupo los necesita para su estado). */
        const val ID_BASE = 0x5A_0100
    }
}
