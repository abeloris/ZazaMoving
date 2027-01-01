package es.zazamoving.feature.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.theme.ZazaTheme
import es.zazamoving.core.net.CallResult
import es.zazamoving.core.net.Feature
import es.zazamoving.core.net.FeatureSummary
import es.zazamoving.core.net.HealthStatus
import es.zazamoving.core.net.Service
import es.zazamoving.core.net.ServiceStats
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.Texts

@Composable
fun ConnectionRoute(viewModel: ConnectionViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ConnectionScreen(state, viewModel::probe, viewModel::reset, modifier)
}

/** Panel para usuarios técnicos: qué tal responde cada servidor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(state: ConnectionUiState, onProbe: () -> Unit, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // La hoja la pinta quien la abre: aquí solo el color del texto.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
            val text = Modifier.padding(horizontal = CardSidePadding + 4.dp)
            Text(stringResource(R.string.connection_title), style = MaterialTheme.typography.headlineSmall, modifier = text)
            Text(
                stringResource(R.string.connection_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = text.padding(top = 4.dp),
            )
            val stats = state.services
            Text(
                text = if (stats.isEmpty()) stringResource(R.string.connection_empty) else summary(context, FeatureSummary.of(stats.associateBy { it.service })),
                style = MaterialTheme.typography.bodyMedium,
                modifier = text.padding(top = 16.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = CardSidePadding, end = CardSidePadding, top = 12.dp)) {
                FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = onProbe, enabled = !state.probing) {
                    Text(stringResource(if (state.probing) R.string.connection_probing else R.string.connection_probe))
                }
                TextButton(shapes = ButtonDefaults.shapes(), onClick = onReset) { Text(stringResource(R.string.connection_reset)) }
            }
            if (stats.isNotEmpty()) {
                ListHeader(stringResource(R.string.connection_details))
                stats.forEachIndexed { index, item ->
                    GroupedRow(index, stats.size, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        ServiceRow(item, state.nowMillis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceRow(item: ServiceStats, nowMillis: Long) {
    val context = LocalContext.current
    val color = item.status.color()
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(12.dp)
                .background(color, CircleShape),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Text(stringResource(item.service.label), style = MaterialTheme.typography.titleSmall)
            Text(
                item.service.host.ifEmpty { item.last?.endpoint.orEmpty() },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                detail(context, item, nowMillis),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            stringResource(item.status.label),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** El color de cada estado, del tema (en oscuro, algo más luminosos). */
@Composable
fun HealthStatus.color(): Color = when (this) {
    HealthStatus.OK -> ZazaTheme.colors.healthOk
    HealthStatus.DEGRADED -> ZazaTheme.colors.healthDegraded
    HealthStatus.FAILING -> ZazaTheme.colors.healthFailing
    HealthStatus.UNUSED -> ZazaTheme.colors.healthUnused
}

private val HealthStatus.label: Int
    get() = when (this) {
        HealthStatus.OK -> R.string.connection_status_ok
        HealthStatus.DEGRADED -> R.string.connection_status_degraded
        HealthStatus.FAILING -> R.string.connection_status_failing
        HealthStatus.UNUSED -> R.string.connection_status_unused
    }

private val Service.label: Int
    get() = when (this) {
        Service.BIZI_GBFS -> R.string.service_bizi_gbfs
        Service.PORTAL_BIZI -> R.string.service_portal_bizi
        Service.PORTAL_BUS_STOPS -> R.string.service_portal_bus_stops
        Service.PORTAL_BUS_TIMES -> R.string.service_portal_bus_times
        Service.PORTAL_BUS_LINES -> R.string.service_portal_bus_lines
        Service.PORTAL_TRAM -> R.string.service_portal_tram
        Service.AVANZA_TIMES -> R.string.service_avanza_times
        Service.AVANZA_ALERTS -> R.string.service_avanza_alerts
        Service.TRANSITOUS -> R.string.service_transitous
        Service.PHOTON -> R.string.service_photon
        Service.NOMINATIM -> R.string.service_nominatim
        Service.GITHUB -> R.string.service_github
        Service.OTHER -> R.string.service_other
    }

private fun detail(context: Context, item: ServiceStats, now: Long): String {
    val lines = mutableListOf<String>()
    item.last?.let { last ->
        lines += context.getString(R.string.connection_last, resultText(context, last.result), last.durationMillis.toInt(), ago(context, now, last.atMillis))
        lines += last.endpoint
    }
    val res = context.resources
    lines += context.getString(
        R.string.connection_counts,
        res.getQuantityString(R.plurals.connection_calls, item.calls, item.calls),
        res.getQuantityString(R.plurals.connection_failures, item.failures, item.failures),
        (item.averageMillis ?: 0).toInt(),
    )
    item.lastFailure?.takeIf { it != item.last }?.let { failure ->
        lines += context.getString(R.string.connection_last_failure, ago(context, now, failure.atMillis), resultText(context, failure.result))
    }
    if (item.consecutiveFailures > 0) {
        lines += context.getString(
            R.string.connection_last_success,
            item.lastSuccessMillis?.let { ago(context, now, it) } ?: context.getString(R.string.connection_never),
        )
    }
    return lines.joinToString("\n")
}

private fun summary(context: Context, summary: FeatureSummary): String {
    if (summary.looksLikeOwnConnection) return context.getString(R.string.health_summary_offline)
    fun names(features: List<Feature>) = Texts.joinNames(context, features.map { Texts.featureName(context, it) })
    val parts = mutableListOf<String>()
    parts += if (summary.down.isEmpty()) {
        context.getString(R.string.health_summary_ok)
    } else {
        context.getString(R.string.health_summary_down, names(summary.down))
    }
    if (summary.working.isNotEmpty() && summary.down.isNotEmpty()) {
        parts += context.getString(R.string.health_summary_working, names(summary.working))
    }
    return parts.joinToString("\n\n")
}

private fun ago(context: Context, now: Long, then: Long): String {
    val seconds = ((now - then) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> context.getString(R.string.connection_ago_s, seconds)
        seconds < 3600 -> context.getString(R.string.connection_ago_min, seconds / 60)
        else -> context.getString(R.string.connection_ago_h, seconds / 3600)
    }
}

private fun resultText(context: Context, result: CallResult): String = when (result) {
    is CallResult.Ok -> context.getString(R.string.result_ok, result.statusCode, sizeText(result.bytes))
    is CallResult.HttpError -> context.getString(R.string.result_http, result.statusCode)
    CallResult.Empty -> context.getString(R.string.result_empty)
    is CallResult.NoData -> context.getString(R.string.result_no_data, result.statusCode)
    CallResult.Timeout -> context.getString(R.string.result_timeout)
    is CallResult.NetworkError -> context.getString(R.string.result_network, result.detail)
    is CallResult.Unreadable -> context.getString(R.string.result_unreadable, result.detail)
}

private fun sizeText(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${bytes / 1024} KB"
