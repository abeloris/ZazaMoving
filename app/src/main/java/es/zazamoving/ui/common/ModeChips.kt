package es.zazamoving.ui.common

import android.content.res.ColorStateList
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.transport.TransportMode
import com.google.android.material.R as MR

/**
 * Chips Bizi / Bus / Tranvía del mapa: opacos para leerse sobre cualquier calle.
 * Activo, tinte suave del color del modo; inactivo, blanco y apagado.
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
        val base = ContextCompat.getColor(context, R.color.map_control)
        val tinted = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(modeColor, TINT_ALPHA), base)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        chip.chipBackgroundColor = ColorStateList(states, intArrayOf(tinted, base))
        chip.setTextColor(
            ColorStateList(
                states,
                intArrayOf(MaterialColors.getColor(chip, MR.attr.colorOnSurface), MaterialColors.getColor(chip, MR.attr.colorOnSurfaceVariant)),
            ),
        )
        chip.chipIconTint = ColorStateList(states, intArrayOf(modeColor, ColorUtils.setAlphaComponent(modeColor, OFF_ICON_ALPHA)))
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

    private companion object {
        /** Tinte del color del modo sobre el blanco de los controles, activo (~25 %). */
        const val TINT_ALPHA = 0x40

        /** Icono apagado, inactivo (~45 %). */
        const val OFF_ICON_ALPHA = 0x73
    }
}
