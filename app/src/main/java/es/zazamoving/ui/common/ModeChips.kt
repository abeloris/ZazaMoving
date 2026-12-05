package es.zazamoving.ui.common

import android.content.res.ColorStateList
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.transport.TransportMode

/**
 * Fila de chips Bizi / Bus / Tranvía para activar o desactivar modos. En el
 * mapa ([onMap]) van como los botones redondos: blancos, con sombra, y el
 * icono gris cuando el modo está oculto.
 */
class ModeChips(
    group: ChipGroup,
    private val onMap: Boolean = false,
    private val onChange: (TransportMode, Boolean) -> Unit,
) {
    private val chips: Map<TransportMode, Chip> = TransportMode.entries.associateWith { mode ->
        val context = group.context
        val layout = if (onMap) R.layout.item_map_mode_chip else R.layout.item_mode_chip
        val chip = LayoutInflater.from(context).inflate(layout, group, false) as Chip
        chip.text = context.getString(ModeStyle.label(mode))
        chip.setChipIconResource(ModeStyle.icon(mode))
        val modeColor = ContextCompat.getColor(context, ModeStyle.color(mode))
        chip.chipIconTint = if (onMap) {
            val off = MaterialColors.getColor(chip, com.google.android.material.R.attr.colorOutline)
            ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(modeColor, off))
        } else {
            ColorStateList.valueOf(modeColor)
        }
        chip.setOnClickListener { onChange(mode, chip.isChecked) }
        group.addView(chip)
        chip
    }

    fun render(visible: Set<TransportMode>) {
        chips.forEach { (mode, chip) ->
            val checked = mode in visible
            if (chip.isChecked != checked) chip.isChecked = checked
        }
    }
}
