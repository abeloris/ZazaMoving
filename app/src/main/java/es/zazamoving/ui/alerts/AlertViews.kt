package es.zazamoving.ui.alerts

import android.content.Context
import android.content.res.ColorStateList
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.ChipGroup
import es.zazamoving.R
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.databinding.ItemAlertBinding
import es.zazamoving.ui.common.ModeStyle

/** Cómo se pinta un aviso: icono, color, línea de detalle y etiquetas de líneas. Lo comparten lista y fichas. */
object AlertViews {

    @DrawableRes
    fun icon(source: AlertSource): Int = when (source) {
        AlertSource.TRAM -> ModeStyle.icon(TransportMode.TRAM)
        AlertSource.BUS -> ModeStyle.icon(TransportMode.BUS)
    }

    @ColorRes
    fun color(source: AlertSource): Int = when (source) {
        AlertSource.TRAM -> ModeStyle.color(TransportMode.TRAM)
        AlertSource.BUS -> ModeStyle.color(TransportMode.BUS)
    }

    fun paintIcon(view: ImageView, source: AlertSource) {
        view.setImageResource(icon(source))
        // Bus cuadrado y tranvía redondo, como en el mapa y en Cerca.
        view.setBackgroundResource(ModeStyle.badgeShape(if (source == AlertSource.TRAM) TransportMode.TRAM else TransportMode.BUS))
        view.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(view.context, color(source)))
    }

    /**
     * Línea pequeña encima del título: de dónde viene y cuándo. "Avanza · 25 nov · Tus líneas".
     */
    fun meta(context: Context, alert: ServiceAlert, nowMillis: Long, yourLines: Boolean = false): String {
        val parts = mutableListOf<String>()
        when (alert.source) {
            AlertSource.TRAM -> parts += context.getString(R.string.alerts_kind_tram)
            AlertSource.BUS -> parts += alert.publishedAt
                ?.let { context.getString(R.string.alerts_kind_bus, shortDate(context, it, nowMillis)) }
                ?: context.getString(R.string.alerts_kind_bus_undated)
        }
        if (yourLines) parts += context.getString(R.string.alerts_your_lines)
        return parts.joinToString(" · ")
    }

    /** "25 nov", con el año sólo si no es el actual. */
    private fun shortDate(context: Context, millis: Long, nowMillis: Long): String {
        val sameYear = java.util.Calendar.getInstance().run {
            timeInMillis = nowMillis
            val year = get(java.util.Calendar.YEAR)
            timeInMillis = millis
            year == get(java.util.Calendar.YEAR)
        }
        var flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        flags = flags or if (sameYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
        return DateUtils.formatDateTime(context, millis, flags)
    }

    /**
     * Lo que enseña una fila, ya calculado (fuera del hilo principal). Al
     * pintar sólo se ponen textos: comparar dos tarjetas iguales evita
     * repintar una fila que no ha cambiado.
     */
    data class Card(
        val id: String,
        val source: AlertSource,
        val meta: String,
        val title: String,
        /** Etiquetas de línea a la vista y si van resaltadas; la última puede ser "+12". */
        val tags: List<Pair<String, Boolean>>,
        val preview: String,
        /** Afecta a líneas de tus paradas favoritas. */
        val yours: Boolean = false,
    )

    /** Más etiquetas no caben bien en una fila: el resto se resume en "+N". */
    private const val MAX_TAGS = 10

    /** Lo justo para dos líneas: medir y cortar un texto de miles de caracteres en cada pintado es caro. */
    private const val PREVIEW_CHARS = 220

    fun card(
        context: Context,
        alert: ServiceAlert,
        nowMillis: Long,
        favouriteLines: Set<String> = emptySet(),
    ): Card {
        val isFavourite = { line: String -> favouriteLines.any { it.equals(line, ignoreCase = true) } }
        val yours = alert.source == AlertSource.BUS && alert.lines.any(isFavourite)
        // Las tuyas primero, para que no queden escondidas tras el "+N".
        val ordered = if (yours) alert.lines.sortedByDescending(isFavourite) else alert.lines
        val shown = ordered.take(MAX_TAGS).map { it to (!yours || isFavourite(it)) }
        val hidden = ordered.size - shown.size
        val tags = if (hidden > 0) shown + ("+$hidden" to !yours) else shown
        val preview = when {
            alert.body.isNotBlank() -> alert.body.take(PREVIEW_CHARS).replace('\n', ' ')
            alert.stops.isNotEmpty() -> context.getString(R.string.alerts_at_stops, alert.stops.joinToString(", "))
            else -> ""
        }
        return Card(alert.id, alert.source, meta(context, alert, nowMillis, yours), alert.title, tags, preview, yours)
    }

    /** Pinta una tarjeta en una fila (lista de avisos y ficha de parada). */
    fun bind(binding: ItemAlertBinding, card: Card) {
        paintIcon(binding.icon, card.source)
        binding.meta.text = card.meta
        // Los que te afectan, con la línea de arriba en el color principal.
        binding.meta.setTextColor(
            com.google.android.material.color.MaterialColors.getColor(
                binding.meta,
                if (card.yours) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant,
            ),
        )
        binding.title.text = card.title
        fillTags(binding.lines, card.source, card.tags)
        binding.body.text = card.preview
        binding.body.isVisible = card.preview.isNotEmpty()
    }

    /** Etiquetas de las líneas afectadas en todas sus líneas (ficha de un aviso). */
    fun fillLines(group: ChipGroup, alert: ServiceAlert) = fillTags(group, alert.source, alert.lines.map { it to true })

    /**
     * Etiquetas del color del modo; las no resaltadas, más apagadas (así las
     * tuyas se ven antes). Reutiliza las vistas que ya tiene el grupo.
     */
    private fun fillTags(group: ChipGroup, source: AlertSource, tags: List<Pair<String, Boolean>>) {
        group.isVisible = tags.isNotEmpty()
        val context = group.context
        val mode = if (source == AlertSource.TRAM) TransportMode.TRAM else TransportMode.BUS
        val tint = ColorStateList.valueOf(ContextCompat.getColor(context, ModeStyle.color(mode)))
        while (group.childCount > tags.size) group.removeViewAt(group.childCount - 1)
        val inflater = LayoutInflater.from(context)
        tags.forEachIndexed { index, (text, strong) ->
            val tag = group.getChildAt(index) as TextView?
                ?: (inflater.inflate(R.layout.item_line_tag, group, false) as TextView).also { group.addView(it) }
            tag.text = text
            tag.backgroundTintList = tint
            tag.alpha = if (strong) 1f else 0.55f
        }
    }
}
