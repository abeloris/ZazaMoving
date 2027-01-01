package es.zazamoving.core.ui.alerts

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.ui.LineBadge
import es.zazamoving.core.ui.ModeBadge
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.color
import java.util.Calendar
import es.zazamoving.core.designsystem.R as DR

/** Una etiqueta de línea de un aviso; las no resaltadas van apagadas (así las tuyas se ven antes). */
@Immutable
data class LineTag(val text: String, val strong: Boolean = true)

/**
 * Lo que enseña la fila de un aviso, ya calculado fuera de la pantalla. Las tuyas
 * (líneas de tus paradas favoritas) van primero, para que no queden tras el "+N".
 */
@Immutable
data class AlertCard(
    val alert: ServiceAlert,
    val tags: List<LineTag>,
    /** Afecta a líneas de tus paradas favoritas. */
    val yours: Boolean,
) {
    val id: String get() = alert.id

    companion object {
        /** Más etiquetas no caben bien en una fila: el resto se resume en "+N". */
        private const val MAX_TAGS = 10

        fun of(alert: ServiceAlert, favouriteLines: Set<String> = emptySet()): AlertCard {
            val isFavourite = { line: String -> favouriteLines.any { it.equals(line, ignoreCase = true) } }
            val yours = alert.source == AlertSource.BUS && alert.lines.any(isFavourite)
            val ordered = if (yours) alert.lines.sortedByDescending(isFavourite) else alert.lines
            val shown = ordered.take(MAX_TAGS).map { LineTag(it, strong = !yours || isFavourite(it)) }
            val hidden = ordered.size - shown.size
            val tags = if (hidden > 0) shown + LineTag("+$hidden", strong = !yours) else shown
            return AlertCard(alert, tags, yours)
        }
    }
}

/** El modo de cada fuente: de él salen el color, el icono y la forma de la insignia. */
val AlertSource.mode: TransportMode
    get() = when (this) {
        AlertSource.TRAM -> TransportMode.TRAM
        AlertSource.BUS -> TransportMode.BUS
    }

/** Etiquetas de las líneas afectadas, del color del modo. */
@Composable
fun LineTags(source: AlertSource, tags: List<LineTag>, modifier: Modifier = Modifier) {
    val color = source.mode.color()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        tags.forEach { tag -> LineBadge(tag.text, color, Modifier.alpha(if (tag.strong) 1f else 0.55f)) }
    }
}

/** Línea pequeña encima del título: de dónde viene y cuándo. "Avanza · 25 nov · Tus líneas". */
@Composable
fun alertMeta(alert: ServiceAlert, nowMillis: Long, yours: Boolean = false): String {
    val context = LocalContext.current
    val kind = when (alert.source) {
        AlertSource.TRAM -> stringResource(R.string.alerts_kind_tram)
        AlertSource.BUS -> alert.publishedAt
            ?.let { stringResource(R.string.alerts_kind_bus, shortDate(context, it, nowMillis)) }
            ?: stringResource(R.string.alerts_kind_bus_undated)
    }
    return if (yours) kind + " · " + stringResource(R.string.alerts_your_lines) else kind
}

/** "25 nov", con el año solo si no es el actual. */
private fun shortDate(context: Context, millis: Long, nowMillis: Long): String {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = nowMillis
    val year = calendar.get(Calendar.YEAR)
    calendar.timeInMillis = millis
    val sameYear = year == calendar.get(Calendar.YEAR)
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or
        if (sameYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
    return DateUtils.formatDateTime(context, millis, flags)
}

/** Lo justo para dos líneas: cortar un texto de miles de caracteres en cada pintado es caro. */
private const val PREVIEW_CHARS = 220

@Composable
private fun preview(alert: ServiceAlert): String = when {
    alert.body.isNotBlank() -> alert.body.take(PREVIEW_CHARS).replace('\n', ' ')
    alert.stops.isNotEmpty() -> stringResource(R.string.alerts_at_stops, alert.stops.joinToString(", "))
    else -> ""
}

/** El contenido de la fila de un aviso (lista de avisos y ficha de parada); el fondo lo pone quien la usa. */
@Composable
fun AlertRowContent(card: AlertCard, nowMillis: Long, modifier: Modifier = Modifier) {
    val alert = card.alert
    Row(modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        ModeBadge(alert.source.mode, Modifier.padding(top = 2.dp), size = 36.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = alertMeta(alert, nowMillis, card.yours),
                style = MaterialTheme.typography.labelMedium,
                // Los que te afectan, con la línea de arriba en el color principal.
                color = if (card.yours) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = alert.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.tags.isNotEmpty()) {
                LineTags(alert.source, card.tags, Modifier.padding(top = 6.dp))
            }
            val preview = preview(alert)
            if (preview.isNotEmpty()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Un aviso entero: texto completo, líneas, de dónde sale y enlace a la fuente. */
@Composable
fun AlertDetail(alert: ServiceAlert, nowMillis: Long, onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeBadge(alert.source.mode)
            Spacer(Modifier.width(14.dp))
            Text(
                text = alertMeta(alert, nowMillis),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        SelectionContainer {
            Column {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp),
                )
                if (alert.lines.isNotEmpty()) {
                    LineTags(alert.source, alert.lines.map { LineTag(it) }, Modifier.padding(top = 8.dp))
                }
                val body = listOfNotNull(
                    alert.body.takeIf { it.isNotBlank() },
                    alert.stops.takeIf { it.isNotEmpty() }
                        ?.let { stringResource(R.string.alerts_at_stops, it.joinToString(", ")) },
                ).joinToString("\n\n")
                if (body.isNotEmpty()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyLarge.run { copy(lineHeight = lineHeight * 1.15f) },
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
        Text(
            text = stringResource(
                when (alert.source) {
                    AlertSource.TRAM -> R.string.alerts_source_tram
                    AlertSource.BUS -> R.string.alerts_source_bus
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp),
        )
        alert.url?.let { url ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { onOpenUrl(url) }) {
                    Icon(painterResource(DR.drawable.ic_open_in_new), contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.alerts_more_info))
                }
            }
        }
    }
}
