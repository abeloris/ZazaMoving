package es.zazamoving.feature.favourites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.DataError
import es.zazamoving.core.designsystem.component.CountTile
import es.zazamoving.core.designsystem.component.MenuAction
import es.zazamoving.core.designsystem.component.OverflowMenu
import es.zazamoving.core.designsystem.component.Pill
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.ui.LineBadge
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.StopBadge
import es.zazamoving.core.ui.Texts
import es.zazamoving.core.ui.color
import java.text.NumberFormat

/** Como mucho, tantas llegadas por parada. */
private const val MAX_ARRIVALS = 3

/**
 * Una parada favorita como panel de llegadas: próximos buses o tranvías, o bicis y
 * anclajes en grande; si no hay nada que enseñar, una línea que dice por qué.
 */
@Composable
fun FavouriteStopContent(card: FavouriteCard, menu: List<MenuAction>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val item = card.item
    val stop = item.stop
    Column(modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StopBadge(stop, item.riding, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stop.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    text = when (stop) {
                        is BusStop -> stringResource(R.string.favourite_bus_post, stop.number)
                        is TramStop -> Texts.tram(context, stop)
                        is BiziStation -> stringResource(R.string.bizi_station_number, stop.number ?: "–")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Texts.distance(context, item.distanceMeters)?.let { Pill(it, Modifier.padding(start = 8.dp)) }
            OverflowMenu(menu, stringResource(R.string.favourite_options))
        }

        val live = when (stop) {
            is BusStop -> card.live?.arrivals
            is TramStop -> item.next
            is BiziStation -> null
        }
        val next = live?.sorted().orEmpty().take(MAX_ARRIVALS)
        val inner = Modifier.padding(end = 12.dp)
        if (stop is BiziStation && stop.inService) {
            Row(inner.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val number = NumberFormat.getIntegerInstance()
                CountTile(number.format(stop.bikesAvailable), stringResource(R.string.bizi_bikes_label), Modifier.weight(1f))
                CountTile(number.format(stop.docksAvailable), stringResource(R.string.favourite_docks_short), Modifier.weight(1f))
            }
        }
        if (next.isNotEmpty()) {
            Column(inner.padding(top = 8.dp)) {
                next.forEach { arrival ->
                    Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(arrival.line, stop.mode.color(), large = true)
                        Text(
                            text = arrival.destination,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                        )
                        Text(
                            text = Texts.estimate(context, arrival.estimate),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
        val error = card.live?.error
        val note = when {
            stop is BiziStation && !stop.inService -> stringResource(R.string.bizi_out_of_service)
            stop is BiziStation -> null
            stop is BusStop && stop.isRural -> stringResource(R.string.favourite_no_live)
            next.isNotEmpty() && live?.source?.isSchedule == true -> stringResource(R.string.tram_schedule_note)
            next.isNotEmpty() -> null
            error is DataError.NoLiveTimes -> stringResource(R.string.favourite_no_times)
            error != null -> Texts.shortError(context, error)
            stop is BusStop && (card.live == null || card.live.loading) -> stringResource(R.string.favourite_loading)
            live != null -> stringResource(R.string.arrivals_empty)
            stop is TramStop -> stringResource(R.string.favourite_loading)
            else -> null
        }
        if (note != null) {
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = inner.padding(top = 6.dp),
            )
        }
    }
}
