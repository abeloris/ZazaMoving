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
 * Fila de chips Bizi / Bus / Tranvía del mapa para activar o desactivar
 * modos: como los botones redondos (blancos, con sombra) y el icono gris
 * cuando el modo está oculto. En Cerca van como botones: ver [ModeToggles].
 */
class ModeChips(
    group: ChipGroup,
    private val onChange: (TransportMode, Boolean) -> Unit,
) {
    private val chips: Map<TransportMode, Chip> = TransportMode.entries.associateWith { mode ->
        val context = group.context
        val chip = LayoutInflater.from(context).inflate(R.layout.item_map_mode_chip, group, false) as Chip
        chip.text = context.getString(ModeStyle.label(mode))
        chip.setChipIconResource(ModeStyle.icon(mode))
        val modeColor = ContextCompat.getColor(context, ModeStyle.color(mode))
        val off = MaterialColors.getColor(chip, com.google.android.material.R.attr.colorOutline)
        chip.chipIconTint = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(modeColor, off))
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
