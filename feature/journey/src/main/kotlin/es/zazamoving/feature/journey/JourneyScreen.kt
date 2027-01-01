package es.zazamoving.feature.journey

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.ConnectedChoice
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyFilter
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.ui.JourneyTexts
import es.zazamoving.core.ui.LegChips
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.Texts
import es.zazamoving.data.places.PlacePoint
import java.util.Calendar
import es.zazamoving.core.designsystem.R as DR

/** Lo que Cómo llegar pide fuera: volver, elegir un sitio y enseñar un viaje en el mapa. */
class JourneyNavigation(
    val back: () -> Unit = {},
    val pickFrom: () -> Unit = {},
    val pickTo: () -> Unit = {},
    val showOnMap: (Journey, destination: String) -> Unit = { _, _ -> },
)

@Composable
fun JourneyRoute(viewModel: JourneyViewModel, navigation: JourneyNavigation, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bizi by viewModel.bizi.collectAsStateWithLifecycle()
    JourneyScreen(
        state = state,
        bizi = bizi,
        actions = JourneyActions(
            swap = viewModel::swap,
            departure = viewModel::setDeparture,
            filter = viewModel::setFilter,
            retry = viewModel::retry,
            dismissBusNotice = viewModel::dismissBusNotice,
        ),
        navigation = navigation,
        modifier = modifier,
    )
}

class JourneyActions(
    val swap: () -> Unit = {},
    /** null = salir ahora. */
    val departure: (Long?) -> Unit = {},
    val filter: (JourneyFilter) -> Unit = {},
    val retry: () -> Unit = {},
    val dismissBusNotice: () -> Unit = {},
)

/**
 * Planificador: origen, destino, hora y las opciones de bus/tranvía y de Bizi
 * mezcladas por hora de llegada. Tocar una la dibuja en el mapa.
 */
@Composable
fun JourneyScreen(
    state: JourneyState,
    bizi: Map<String, BiziStation>,
    actions: JourneyActions,
    navigation: JourneyNavigation,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val shown = state.shown
    Surface(modifier.fillMaxSize()) {
        // La barra de estado ya la deja fuera la actividad (overlay_host).
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "top", contentType = "top") {
                Column {
                    IconButton(onClick = navigation.back, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) {
                        Icon(painterResource(DR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                    ScreenTitle(stringResource(R.string.journey_title))
                    Places(state, actions.swap, navigation)
                    Row(Modifier.padding(start = CardSidePadding, end = CardSidePadding, top = 12.dp)) {
                        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { pickingTime = true }) {
                            Icon(painterResource(DR.drawable.ic_schedule), contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                state.departureMillis?.let { stringResource(R.string.journey_leave_at, JourneyTexts.time(context, it)) }
                                    ?: stringResource(R.string.journey_leave_now),
                            )
                        }
                    }
                    ConnectedChoice(
                        options = JourneyFilter.entries,
                        selected = state.filter,
                        onSelect = actions.filter,
                        label = {
                            stringResource(
                                when (it) {
                                    JourneyFilter.ALL -> R.string.journey_filter_all
                                    JourneyFilter.BUS -> R.string.journey_filter_bus
                                    JourneyFilter.TRAM -> R.string.journey_filter_tram
                                    JourneyFilter.BIZI -> R.string.journey_filter_bizi
                                },
                            )
                        },
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    LinearWavyProgressIndicator(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CardSidePadding, vertical = 10.dp)
                            .alpha(if (state.loading) 1f else 0f),
                    )
                }
            }
            val message = when {
                state.blocker == JourneyBlocker.NO_DESTINATION -> context.getString(R.string.journey_pick_destination)
                state.blocker == JourneyBlocker.NO_LOCATION -> context.getString(R.string.journey_no_location)
                state.blocker == JourneyBlocker.SAME_PLACE -> context.getString(R.string.journey_same_place)
                state.error != null -> Texts.error(context, state.error) + "\n" + context.getString(R.string.journey_tap_retry)
                state.loading && shown.isEmpty() -> context.getString(R.string.journey_loading)
                state.all != null && state.all.isEmpty() -> context.getString(R.string.journey_none)
                state.all != null && shown.isEmpty() -> context.getString(R.string.journey_none_filter)
                else -> null
            }
            if (message != null) {
                item(key = "message", contentType = "message") {
                    val retry = if (state.error != null) Modifier.clickable(onClick = actions.retry) else Modifier
                    EmptyTile(
                        message,
                        retry,
                        icon = painterResource(
                            when {
                                state.error != null -> DR.drawable.ic_refresh
                                state.loading -> DR.drawable.ic_schedule
                                else -> DR.drawable.ic_info
                            },
                        ),
                    )
                }
            }
            // Avanza no publica horarios al día: las horas de bus sin tiempo real son estimaciones.
            if (!state.busNoticeDismissed && shown.any { journey -> journey.legs.any { it.estimated } }) {
                item(key = "bus_notice", contentType = "notice") {
                    GroupedRow(0, 1, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                            Text(
                                stringResource(R.string.journey_bus_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = actions.dismissBusNotice) {
                                Icon(
                                    painterResource(DR.drawable.ic_close),
                                    contentDescription = stringResource(R.string.journey_bus_notice_close),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
            if (shown.isNotEmpty()) {
                item(key = "header", contentType = "header") { ListHeader(stringResource(R.string.journey_options)) }
            }
            itemsIndexed(shown, contentType = { _, _ -> "journey" }) { index, journey ->
                // Cada opción, su tarjeta.
                GroupedRow(
                    first = true,
                    last = true,
                    gapAbove = if (index == 0) 0.dp else 8.dp,
                    onClick = { navigation.showOnMap(journey, state.to?.name.orEmpty()) },
                ) {
                    JourneyCard(journey, bizi)
                }
            }
            // La atribución solo junto a las rutas, que es lo que viene de ahí.
            if (shown.isNotEmpty()) {
                item(key = "attribution", contentType = "attribution") {
                    Text(
                        stringResource(R.string.journey_attribution),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { runCatching { uriHandler.openUri(TRANSITOUS_SOURCES_URL) } }
                            .padding(horizontal = CardSidePadding + 4.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
    if (pickingTime) {
        DepartureDialog(
            onPick = {
                pickingTime = false
                actions.departure(it)
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** Desde y hasta en una tarjeta; tocar uno abre el buscador, el botón los intercambia. */
@Composable
private fun Places(state: JourneyState, onSwap: () -> Unit, navigation: JourneyNavigation) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CardSidePadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PlaceField(stringResource(R.string.journey_from), state.from, state.from?.name.orEmpty(), navigation.pickFrom)
                HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
                PlaceField(stringResource(R.string.journey_to), state.to, state.to?.name ?: stringResource(R.string.search_destination_hint), navigation.pickTo)
            }
            FilledTonalIconButton(shapes = IconButtonDefaults.shapes(), onClick = onSwap, modifier = Modifier.padding(end = 8.dp)) {
                Icon(painterResource(DR.drawable.ic_swap), contentDescription = stringResource(R.string.journey_swap))
            }
        }
    }
}

@Composable
private fun PlaceField(label: String, point: PlacePoint?, value: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Icon(
            painterResource(if (point?.isMyLocation == true) DR.drawable.ic_my_location else DR.drawable.ic_place),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.padding(start = 16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Una opción: horas, la duración en grande, los tramos y una línea de contexto. */
@Composable
private fun JourneyCard(journey: Journey, bizi: Map<String, BiziStation>) {
    val context = LocalContext.current
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(JourneyTexts.times(context, journey), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(JourneyTexts.duration(context, journey.durationMillis), style = MaterialTheme.typography.headlineSmall)
        }
        LegChips(journey, Modifier.padding(top = 10.dp))
        val summary = JourneyTexts.summary(context, journey, bizi)
        if (summary.isNotEmpty()) {
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** Elegir la hora de salida; una hora que ya pasó hoy se entiende como mañana. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DepartureDialog(onPick: (Long?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val now = remember { Calendar.getInstance() }
    val picker = rememberTimePickerState(
        initialHour = now.get(Calendar.HOUR_OF_DAY),
        initialMinute = now.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                val chosen = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, picker.hour)
                    set(Calendar.MINUTE, picker.minute)
                    set(Calendar.SECOND, 0)
                    if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
                }
                onPick(chosen.timeInMillis)
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { onPick(null) }) { Text(stringResource(R.string.journey_leave_now)) } },
        text = { TimePicker(picker) },
    )
}

private const val TRANSITOUS_SOURCES_URL = "https://transitous.org/sources/"
