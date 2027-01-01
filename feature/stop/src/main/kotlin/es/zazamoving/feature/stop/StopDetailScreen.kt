package es.zazamoving.feature.stop

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import es.zazamoving.core.DataError
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.CountTile
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.ui.LineBadge
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.StopBadge
import es.zazamoving.core.ui.Texts
import es.zazamoving.core.ui.alerts.AlertCard
import es.zazamoving.core.ui.alerts.AlertDetail
import es.zazamoving.core.ui.alerts.AlertRowContent
import es.zazamoving.core.ui.color
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.delay
import es.zazamoving.core.designsystem.R as DR

/** Lo que la ficha pide fuera: cerrarse e ir a otra pantalla. */
class StopDetailNavigation(
    /** null = la ficha ya está sobre el mapa ("Ver en el mapa" solo desde Cerca y Favoritos). */
    val showOnMap: (() -> Unit)? = null,
    val directions: (Stop) -> Unit = {},
    val showLine: (String) -> Unit = {},
    val showAlerts: () -> Unit = {},
)

@Composable
fun StopDetailRoute(viewModel: StopDetailViewModel, navigation: StopDetailNavigation, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Tiempos en directo mientras la ficha está a la vista.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refresh()
                delay(AUTO_REFRESH_MILLIS)
            }
        }
    }
    StopDetailScreen(
        state = state,
        onFavourite = viewModel::toggleFavourite,
        onRefresh = { viewModel.refresh(force = true) },
        navigation = navigation,
        modifier = modifier,
    )
}

/** Ficha de una parada: disponibilidad Bizi o próximos buses/tranvías, en directo, y sus avisos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopDetailScreen(
    state: StopDetailState,
    onFavourite: () -> Unit,
    onRefresh: () -> Unit,
    navigation: StopDetailNavigation,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    var openAlert by rememberSaveable { mutableStateOf<String?>(null) }
    // La hoja la pinta quien la abre (con sus esquinas): aquí solo el color del texto.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        SheetContent(state, onFavourite, onRefresh, navigation, nowMillis, modifier) { openAlert = it }
    }
    val alert = state.alerts.firstOrNull { it.id == openAlert }
    if (alert != null) {
        val uriHandler = LocalUriHandler.current
        ModalBottomSheet(onDismissRequest = { openAlert = null }) {
            AlertDetail(alert, nowMillis, onOpenUrl = { runCatching { uriHandler.openUri(it) } })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetContent(
    state: StopDetailState,
    onFavourite: () -> Unit,
    onRefresh: () -> Unit,
    navigation: StopDetailNavigation,
    nowMillis: Long,
    modifier: Modifier,
    onOpenAlert: (String) -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
        val stop = state.stop ?: return@Column
        Header(stop, state.favourite, onFavourite)
        Actions(stop, navigation)
        (stop as? BusStop)?.lines?.takeIf { it.isNotEmpty() }?.let { Lines(stop, it, navigation.showLine) }
        LinearWavyProgressIndicator(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = TextPadding)
                .padding(top = 10.dp)
                .alpha(if (state.loadingArrivals) 1f else 0f),
        )
        if (stop is BiziStation) Bizi(stop) else Arrivals(stop, state, navigation.showLine)
        Alerts(state, nowMillis, onOpen = onOpenAlert, onMore = navigation.showAlerts)
        val footer = footer(stop, state)
        if (footer.isNotEmpty()) {
            // Se actualiza sola cada 30 s; tocar la hora del dato lo hace ya.
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRefresh)
                    .padding(horizontal = TextPadding, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun Header(stop: Stop, favourite: Boolean, onFavourite: () -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = TextPadding, end = 8.dp)) {
        StopBadge(stop, riding = false, size = 48.dp)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Text(stop.name, style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (stop is BiziStation) stringResource(R.string.bizi_station_number, stop.number ?: "–") else Texts.summary(context, stop),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onFavourite) {
            Icon(
                painterResource(if (favourite) DR.drawable.ic_star else DR.drawable.ic_star_border),
                contentDescription = stringResource(if (favourite) R.string.favourite_remove else R.string.favourite_add),
                tint = if (favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** La acción principal, grande y a lo ancho; "Ver en el mapa" a su lado. */
@Composable
private fun Actions(stop: Stop, navigation: StopDetailNavigation) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = CardSidePadding, end = CardSidePadding, top = 14.dp),
    ) {
        Button(
            shapes = ButtonDefaults.shapes(),
            onClick = { navigation.directions(stop) },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp),
        ) {
            Text(stringResource(R.string.directions))
        }
        navigation.showOnMap?.let { show ->
            FilledTonalButton(
                shapes = ButtonDefaults.shapes(),
                onClick = show,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp),
            ) {
                Text(stringResource(R.string.show_on_map))
            }
        }
    }
}

/** Las líneas del poste; al tocar una se ve su recorrido en el mapa. */
@Composable
private fun Lines(stop: BusStop, lines: List<String>, onLine: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = TextPadding, end = CardSidePadding, top = 14.dp)) {
        Text(
            stringResource(R.string.stop_lines_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.forEach { line ->
                val description = stringResource(R.string.line_show_route, line)
                // Más grande que en los avisos: aquí es un botón.
                val color = stop.mode.color()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(color)
                        .clickable { onLine(line) }
                        .sizeIn(minWidth = 40.dp, minHeight = 32.dp)
                        .semantics { contentDescription = description },
                ) {
                    LineBadge(line, color, large = true)
                }
            }
        }
    }
}

@Composable
private fun Bizi(stop: BiziStation) {
    val number = NumberFormat.getIntegerInstance()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = CardSidePadding, end = CardSidePadding, top = 4.dp),
    ) {
        CountTile(number.format(stop.bikesAvailable), stringResource(R.string.bizi_bikes_label), Modifier.weight(1f), large = true)
        CountTile(number.format(stop.docksAvailable), stringResource(R.string.bizi_docks_label), Modifier.weight(1f), large = true)
    }
    Text(
        text = if (stop.inService) {
            pluralStringResource(R.plurals.bizi_total_docks, stop.totalDocks, stop.totalDocks)
        } else {
            stringResource(R.string.bizi_out_of_service)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = TextPadding, end = TextPadding, top = 8.dp),
    )
}

/** Las llegadas en una tarjeta, la primera (la que importa) con la hora más grande. */
@Composable
private fun Arrivals(stop: Stop, state: StopDetailState, onLine: (String) -> Unit) {
    val context = LocalContext.current
    val live = state.arrivals
    val sorted = live?.sorted().orEmpty()
    ListHeader(stringResource(R.string.arrivals_title), Modifier.padding(top = 0.dp))
    val canShowLine = stop is BusStop && !stop.isRural
    sorted.forEachIndexed { index, arrival ->
        GroupedRow(
            index,
            sorted.size,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            onClick = if (canShowLine && arrival.line.isNotEmpty()) ({ onLine(arrival.line) }) else null,
        ) {
            ArrivalRow(stop, arrival, first = index == 0)
        }
    }
    // "Sin tiempos" no es un fallo de la app: va donde irían las llegadas, no al pie.
    val noTimes = state.arrivalsError as? DataError.NoLiveTimes
    if (noTimes != null || (live != null && live.arrivals.isEmpty())) {
        EmptyTile(noTimes?.let { Texts.error(context, it) } ?: stringResource(R.string.arrivals_empty))
    }
    val messages = live?.messages.orEmpty()
    if (messages.isNotEmpty()) {
        Text(
            text = messages.joinToString("\n") { "• $it" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = TextPadding, end = TextPadding, top = 8.dp),
        )
    }
}

@Composable
private fun ArrivalRow(stop: Stop, arrival: Arrival, first: Boolean) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        LineBadge(arrival.line, stop.mode.color(), Modifier.sizeIn(minWidth = 44.dp), large = true)
        Text(
            text = arrival.destination,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        if (arrival.accessible == true) {
            Icon(
                painterResource(DR.drawable.ic_accessible),
                contentDescription = stringResource(R.string.accessible),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(18.dp),
            )
        }
        val time = MaterialTheme.typography.titleMedium
        Text(Texts.estimate(context, arrival.estimate), style = if (first) time.copy(fontSize = FIRST_TIME_SP.sp, lineHeight = 28.sp) else time)
    }
}

/** Los primeros avisos de la parada, y un enlace a la pestaña si hay más. */
@Composable
private fun Alerts(state: StopDetailState, nowMillis: Long, onOpen: (String) -> Unit, onMore: () -> Unit) {
    if (state.alerts.isEmpty()) return
    val lines = state.stop?.lines.orEmpty().toSet()
    val shown = state.alerts.take(MAX_ALERTS)
    ListHeader(stringResource(R.string.alerts_stop_title))
    shown.forEachIndexed { index, alert ->
        GroupedRow(index, shown.size, color = MaterialTheme.colorScheme.surfaceContainerHigh, onClick = { onOpen(alert.id) }) {
            AlertRowContent(AlertCard.of(alert, lines), nowMillis)
        }
    }
    if (state.alerts.size > shown.size) {
        TextButton(shapes = ButtonDefaults.shapes(), onClick = onMore, modifier = Modifier.padding(start = CardSidePadding - 4.dp, top = 4.dp)) {
            Text(stringResource(R.string.alerts_stop_more))
        }
    }
}

/** Solo cuándo es el dato (y si falla, qué pasa); de dónde viene va en "Diagnóstico de conexión". */
@Composable
private fun footer(stop: Stop, state: StopDetailState): String {
    val context = LocalContext.current
    val error = state.arrivalsError
    if (stop is BiziStation) {
        return listOfNotNull(
            stop.lastUpdated?.let { stringResource(R.string.bizi_last_update, it.substringAfter('T').take(5)) },
            error?.let { Texts.error(context, it) },
        ).joinToString(" · ")
    }
    val live = state.arrivals
    return listOfNotNull(
        // Horario de respaldo (Transitous): que se sepa que no es la posición real del tranvía.
        stringResource(R.string.tram_schedule_note).takeIf { live?.source?.isSchedule == true && live.arrivals.isNotEmpty() },
        error?.takeIf { it !is DataError.NoLiveTimes }?.let { Texts.error(context, it) },
        state.arrivalsFetchedAt?.let { stringResource(R.string.updated_at, DateFormat.getTimeFormat(context).format(Date(it))) },
    ).joinToString(" · ")
}

private val TextPadding = CardSidePadding + 4.dp
private const val AUTO_REFRESH_MILLIS = 30_000L
private const val MAX_ALERTS = 3
private const val FIRST_TIME_SP = 22
