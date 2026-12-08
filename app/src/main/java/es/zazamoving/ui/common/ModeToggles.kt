package es.zazamoving.ui.common

import android.content.res.ColorStateList
import android.graphics.Color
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
 * Filtros Bizi / Bus / Tranvía de Cerca: icono siempre del color del modo; activo,
 * fondo con un tinte suave; inactivo, sólo borde.
 */
class ModeToggles(
    group: ChipGroup,
    private val onChange: (TransportMode, Boolean) -> Unit,
) {
    private var rendering = false

    private val chips: Map<TransportMode, Chip> = TransportMode.entries.associateWith { mode ->
        val context = group.context
        val chip = LayoutInflater.from(context).inflate(R.layout.item_mode_filter_chip, group, false) as Chip
        chip.text = context.getString(ModeStyle.label(mode))
        chip.setChipIconResource(ModeStyle.icon(mode))
        val color = ContextCompat.getColor(context, ModeStyle.color(mode))
        val surface = MaterialColors.getColor(group, MR.attr.colorSurface)
        val tinted = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(color, TINT_ALPHA), surface)
        val outline = MaterialColors.getColor(group, MR.attr.colorOutlineVariant)
        val onSurface = MaterialColors.getColor(group, MR.attr.colorOnSurface)
        val muted = MaterialColors.getColor(group, MR.attr.colorOnSurfaceVariant)
        val checked = intArrayOf(android.R.attr.state_checked)
        val states = arrayOf(checked, intArrayOf())
        chip.chipBackgroundColor = ColorStateList(states, intArrayOf(tinted, Color.TRANSPARENT))
        chip.chipStrokeColor = ColorStateList(states, intArrayOf(Color.TRANSPARENT, outline))
        chip.setTextColor(ColorStateList(states, intArrayOf(onSurface, muted)))
        chip.chipIconTint = ColorStateList(states, intArrayOf(color, ColorUtils.setAlphaComponent(color, OFF_ICON_ALPHA)))
        chip.contentDescription = chip.text
        chip.setOnCheckedChangeListener { _, isChecked -> if (!rendering) onChange(mode, isChecked) }
        group.addView(chip)
        chip
    }

    fun render(visible: Set<TransportMode>) {
        rendering = true
        chips.forEach { (mode, chip) ->
            val on = mode in visible
            if (chip.isChecked != on) chip.isChecked = on
        }
        rendering = false
    }

    private companion object {
        /** Tinte del color del modo sobre el fondo, activo (~22 %). */
        const val TINT_ALPHA = 0x38

        /** Icono del modo apagado, inactivo (~60 %). */
        const val OFF_ICON_ALPHA = 0x99
    }
}
