package es.zazamoving.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.Pill
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.designsystem.R as DR

/** Línea de debajo del nombre: bicis y anclajes, próximos tranvías o las líneas. */
@Composable
fun stopSubtitle(item: StopItem): String {
    val context = LocalContext.current
    val stop = item.stop
    val next = item.next
    return when {
        stop is BiziStation && item.riding && stop.inService -> Texts.biziCounts(context, stop, docksFirst = true)
        stop is TramStop && next != null -> Texts.tramWithTimes(context, stop, next)
        else -> Texts.summary(context, stop)
    }
}

/**
 * El contenido de la fila de una parada (Cerca y la elección del widget): insignia,
 * nombre, resumen, distancia y, con [onFavourite], la estrella. El fondo lo pone quien la usa.
 */
@Composable
fun StopRowContent(item: StopItem, modifier: Modifier = Modifier, onFavourite: (() -> Unit)? = null) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = 72.dp)
            .padding(start = 14.dp, end = if (onFavourite != null) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        StopBadge(item.stop, item.riding)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.stop.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stopSubtitle(item),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Texts.distance(context, item.distanceMeters)?.let { Pill(it, Modifier.padding(start = 8.dp)) }
        if (onFavourite != null) {
            IconButton(onClick = onFavourite) {
                Icon(
                    painter = painterResource(if (item.favourite) DR.drawable.ic_star else DR.drawable.ic_star_border),
                    contentDescription = stringResource(if (item.favourite) R.string.favourite_remove else R.string.favourite_add),
                    tint = if (item.favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
