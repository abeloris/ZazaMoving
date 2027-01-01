package es.zazamoving.feature.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.theme.ZazaTheme
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.ui.ModeFilters
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.color
import es.zazamoving.core.ui.icon
import es.zazamoving.core.designsystem.R as DR

/** La píldora de estado: hora de la última actualización (o el error corto); tocarla actualiza. */
@Immutable
data class StatusPill(
    val text: String = "",
    val description: String = "",
    val refreshing: Boolean = false,
    val warning: Boolean = false,
)

/** Aviso breve bajo los filtros ("Mostrando anclajes libres", "Datos actualizados"…). */
@Immutable
data class MapHint(val text: String, @DrawableRes val icon: Int, val id: Long = System.nanoTime())

/** Lo que enseña la parte de arriba del mapa; lo rellena MapController. */
@Stable
class MapTopState {
    var visibleModes by mutableStateOf(emptySet<TransportMode>())

    /** Sin barra ni filtros (navegando con "Ocultar pestañas", pantalla de bloqueo). */
    var hidden by mutableStateOf(false)
    var status by mutableStateOf(StatusPill())

    /** Con el diagnóstico activado, qué no funciona ("Tranvía sin datos"); null = todo bien. */
    var connection by mutableStateOf<String?>(null)
    var hint by mutableStateOf<MapHint?>(null)
}

class MapTopActions(
    val search: () -> Unit = {},
    val directions: () -> Unit = {},
    val setModeVisible: (TransportMode, Boolean) -> Unit = { _, _ -> },
    val status: () -> Unit = {},
    val connection: () -> Unit = {},
)

/** Búsqueda, filtros, estado y avisos, sobre el mapa. Lo que no es un control deja pasar los toques al mapa. */
@Composable
fun MapTopBar(state: MapTopState, actions: MapTopActions, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        AnimatedVisibility(!state.hidden, enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 }) {
            // Compacta: el buscador y, debajo, los filtros y la hora sueltos sobre el mapa.
            Column {
                SearchBar(actions)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    ModeFilters(
                        state.visibleModes,
                        onChange = actions.setModeVisible,
                        modifier = Modifier.weight(1f),
                        horizontalPadding = 0.dp,
                        offColor = ZazaTheme.colors.mapControl,
                    )
                    Status(state.status, actions.status)
                }
            }
        }
        state.connection?.let { text ->
            Surface(
                onClick = actions.connection,
                shape = RoundedCornerShape(12.dp),
                color = ZazaTheme.colors.mapControl,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 8.dp)
                    .semantics { contentDescription = text },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = 12.dp)) {
                    Icon(painterResource(DR.drawable.ic_warning), contentDescription = null, tint = ZazaTheme.colors.healthFailing, modifier = Modifier.size(16.dp))
                    Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        Hint(state.hint, Modifier.align(Alignment.CenterHorizontally))
    }
}

/** La barra de búsqueda: una píldora con sombra que abre el buscador; "Cómo llegar" a la derecha. */
/** Abre el buscador; "Cómo llegar" dentro, a la derecha. */
@Composable
private fun SearchBar(actions: MapTopActions) {
    Surface(
        onClick = actions.search,
        shape = CircleShape,
        color = ZazaTheme.colors.mapControl,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            Icon(painterResource(DR.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.search_place_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            )
            FilledIconButton(
                shapes = IconButtonDefaults.shapes(),
                onClick = actions.directions,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(painterResource(DR.drawable.ic_directions), contentDescription = stringResource(R.string.journey_title))
            }
        }
    }
}

/**
 * Filtro de un modo, opaco para leerse sobre cualquier calle: activo, tinte suave del color
 * del modo; inactivo, el fondo de los controles con texto e icono apagados.
 */
/** Una línea y ancho limitado: un error largo no puede comerse los filtros (el detalle sale al tocar). */
@Composable
private fun Status(status: StatusPill, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        // Como un chip de los filtros: la hora de la última actualización (o el error corto).
        shape = RoundedCornerShape(8.dp),
        color = ZazaTheme.colors.mapControl,
        shadowElevation = 1.dp,
        modifier = Modifier
            .padding(start = 8.dp)
            .semantics { contentDescription = status.description },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = 12.dp)) {
            if (status.refreshing) {
                LoadingIndicator(Modifier.size(18.dp))
            } else {
                Icon(
                    painterResource(if (status.warning) DR.drawable.ic_warning else DR.drawable.ic_refresh),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                status.text.ifEmpty { stringResource(R.string.loading) },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .widthIn(max = 96.dp),
            )
        }
    }
}

@Composable
private fun Hint(hint: MapHint?, modifier: Modifier) {
    // Se recuerda el último para que no desaparezca el texto mientras se desvanece.
    var last by remember { mutableStateOf(hint) }
    if (hint != null) last = hint
    AnimatedVisibility(hint != null, modifier, enter = fadeIn() + slideInVertically { -it / 3 }, exit = fadeOut() + slideOutVertically { -it / 3 }) {
        val shown = last ?: return@AnimatedVisibility
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 3.dp,
            modifier = Modifier
                .padding(top = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp)) {
                Icon(painterResource(shown.icon), contentDescription = null, tint = MaterialTheme.colorScheme.inversePrimary, modifier = Modifier.size(20.dp))
                Text(shown.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

