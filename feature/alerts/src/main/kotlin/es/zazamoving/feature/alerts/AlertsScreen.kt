package es.zazamoving.feature.alerts

import android.text.format.DateFormat
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.component.ScreenList
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.alerts.AlertDetail
import es.zazamoving.core.ui.alerts.AlertRowContent
import es.zazamoving.core.ui.alerts.mode
import es.zazamoving.core.ui.color
import es.zazamoving.core.ui.icon
import es.zazamoving.core.ui.shortLabel
import java.util.Date
import es.zazamoving.core.designsystem.R as DR

/**
 * Avisos de servicio en dos tarjetas: incidencias del tranvía (en directo) y
 * alteraciones de bus de Avanza (las de tus líneas favoritas primero).
 */
@Composable
fun AlertsRoute(viewModel: AlertsViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    AlertsScreen(state, onRefresh = viewModel::refresh, onOpen = viewModel::open, modifier = modifier)
    selected?.let { alert -> AlertSheet(alert, state.nowMillis, onDismiss = viewModel::close) }
}

@Composable
fun AlertsScreen(
    state: AlertsUiState,
    onRefresh: () -> Unit,
    onOpen: (alertId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenList(refreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier) {
        item(key = "title", contentType = "title") { ScreenTitle(stringResource(R.string.nav_alerts)) }
        state.sections.forEach { section(it, state.nowMillis, onOpen) }
    }
}

private fun LazyListScope.section(section: AlertsSection, nowMillis: Long, onOpen: (String) -> Unit) {
    item(key = "h:${section.source}", contentType = "header") {
        val count = section.cards.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.alerts_count, it, it) }
        ListHeader(
            title = stringResource(if (section.source == AlertSource.TRAM) R.string.alerts_section_tram else R.string.alerts_section_bus),
            icon = painterResource(section.source.mode.icon),
            iconTint = section.source.mode.color(),
            status = listOfNotNull(count, status(section).takeIf { it.isNotEmpty() }).joinToString(" · "),
        )
    }
    if (section.content == SectionContent.ALERTS) {
        itemsIndexed(section.cards, key = { _, card -> "a:" + card.id }, contentType = { _, _ -> "alert" }) { index, card ->
            GroupedRow(index, section.cards.size, onClick = { onOpen(card.id) }) {
                AlertRowContent(card, nowMillis)
            }
        }
    } else {
        item(key = "m:${section.source}", contentType = "message") {
            EmptyTile(
                text = stringResource(
                    when (section.content) {
                        SectionContent.NONE -> if (section.source == AlertSource.TRAM) R.string.alerts_tram_none else R.string.alerts_bus_none
                        SectionContent.LOADING -> R.string.alerts_loading
                        else -> R.string.alerts_never_loaded
                    },
                ),
                icon = painterResource(
                    when (section.content) {
                        SectionContent.NONE -> DR.drawable.ic_check
                        SectionContent.LOADING -> DR.drawable.ic_refresh
                        else -> DR.drawable.ic_warning
                    },
                ),
            )
        }
    }
}

/**
 * "Actualizado a las 17:20", con el error corto si la última lectura falló.
 * De dónde salen los avisos se ve al abrir uno (y en "Diagnóstico de conexión").
 */
@Composable
private fun status(section: AlertsSection): String {
    val time = section.fetchedAt?.let { DateFormat.getTimeFormat(LocalContext.current).format(Date(it)) }
    val error = section.error?.let { stringResource(it.shortLabel) }
    return when {
        time != null && error != null -> stringResource(R.string.alerts_updated_error, time, error)
        time != null -> stringResource(R.string.alerts_updated, time)
        else -> error.orEmpty()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlertSheet(alert: ServiceAlert, nowMillis: Long, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        AlertDetail(
            alert = alert,
            nowMillis = nowMillis.takeIf { it > 0 } ?: System.currentTimeMillis(),
            onOpenUrl = { runCatching { uriHandler.openUri(it) } },
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
    }
}
