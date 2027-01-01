package es.zazamoving.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.SheetColumn
import es.zazamoving.core.ui.R
import es.zazamoving.core.update.AppRelease
import es.zazamoving.data.UpdateState
import es.zazamoving.core.designsystem.R as DR

/** Una versión anterior y sus novedades. */
data class PastVersion(val name: String, val items: List<String>)

/** Novedades: hoja compacta, con las versiones de antes plegadas. */
@Composable
fun WhatsNewSheet(version: String, items: List<String>, history: List<PastVersion>, onClose: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Sheet {
        SheetHeader(DR.drawable.ic_place_celebration, stringResource(R.string.whats_new_title), stringResource(R.string.whats_new_version, version))
        Bullets(items, Modifier.padding(horizontal = CardSidePadding + 4.dp))
        AnimatedVisibility(open) {
            // Lo de antes cabe en algo menos de media pantalla; el resto se desplaza.
            val max = LocalConfiguration.current.screenHeightDp.dp * 0.45f
            Column(
                Modifier
                    .heightIn(max = max)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CardSidePadding),
            ) {
                history.forEach { past ->
                    Text(
                        stringResource(R.string.whats_new_version, past.name),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp),
                    )
                    Bullets(
                        past.items,
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = CardSidePadding - 4.dp, end = CardSidePadding, top = 12.dp)) {
            if (history.isNotEmpty()) {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { open = !open }) {
                    Text(stringResource(R.string.whats_new_history))
                    Spacer(Modifier.width(4.dp))
                    Icon(painterResource(if (open) DR.drawable.ic_expand_less else DR.drawable.ic_expand_more), contentDescription = null, Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Button(shapes = ButtonDefaults.shapes(), onClick = onClose) { Text(stringResource(R.string.whats_new_ok)) }
        }
    }
}

/** "Hay una versión nueva": sus novedades y un botón que la descarga e instala. */
@Composable
fun UpdateSheet(
    release: AppRelease,
    size: String?,
    state: UpdateState,
    needsPermission: Boolean,
    onLater: () -> Unit,
    onUpdate: () -> Unit,
) {
    val text = Modifier.padding(horizontal = CardSidePadding + 4.dp)
    Sheet {
        SheetHeader(
            DR.drawable.ic_download,
            stringResource(R.string.update_title),
            if (size != null) stringResource(R.string.update_version, release.version, size) else release.version,
        )
        Bullets(release.notes.ifEmpty { listOf(stringResource(R.string.update_no_notes)) }, text)
        if (needsPermission) {
            Text(
                stringResource(R.string.update_permission_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = text.padding(top = 12.dp),
            )
        }
        // La descarga sigue aunque se cierre la hoja; aquí solo se enseña cómo va.
        when (state) {
            is UpdateState.Downloading -> LinearWavyProgressIndicator(
                progress = { state.percent / 100f },
                modifier = text
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            )
            is UpdateState.Confirm, UpdateState.Installing -> LinearWavyProgressIndicator(
                text
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            )
            is UpdateState.Failed -> Text(
                stringResource(
                    when (state.reason) {
                        UpdateState.Reason.DOWNLOAD -> R.string.update_failed_download
                        UpdateState.Reason.NOT_OURS -> R.string.update_failed_not_ours
                        UpdateState.Reason.INSTALL -> R.string.update_failed_install
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = text.padding(top = 12.dp),
            )
            UpdateState.Idle -> Unit
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = CardSidePadding - 4.dp, end = CardSidePadding, top = 12.dp)) {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onLater) { Text(stringResource(R.string.update_later)) }
            Spacer(Modifier.weight(1f))
            val busy = state is UpdateState.Downloading || state is UpdateState.Confirm || state is UpdateState.Installing
            Button(shapes = ButtonDefaults.shapes(), onClick = onUpdate, enabled = !busy) {
                Text(
                    when (state) {
                        is UpdateState.Downloading -> stringResource(R.string.update_downloading, state.percent)
                        is UpdateState.Confirm, UpdateState.Installing -> stringResource(R.string.update_installing)
                        is UpdateState.Failed -> stringResource(R.string.update_retry)
                        UpdateState.Idle -> stringResource(R.string.update_now)
                    },
                )
            }
        }
    }
}

@Composable
private fun Sheet(content: @Composable () -> Unit) = SheetColumn { content() }

/** Cabecera en una fila: icono en una "galleta" de color, título y versión. */
@Composable
private fun SheetHeader(icon: Int, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = CardSidePadding + 4.dp, end = CardSidePadding, bottom = 12.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialShapes.Cookie9Sided.toShape()),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Una lista con puntos del color principal. */
@Composable
private fun Bullets(items: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            Row {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
                Text(item, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
