package es.zazamoving.feature.map

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.ui.JourneyTexts
import es.zazamoving.core.ui.LegChips
import es.zazamoving.core.ui.LegList
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.color
import es.zazamoving.core.ui.icon
import kotlinx.coroutines.delay
import es.zazamoving.core.designsystem.R as DR

/** Un sitio buscado o marcado en el mapa. [extra]: lo que dice OSM (horario, teléfono…), llega después. */
@Immutable
data class PickedCard(val name: String, val detail: String, val extra: String, val canSave: Boolean)

/** El recorrido de una línea de bus: número en su color, título y destinos. */
@Immutable
data class LineCard(val line: String, val color: Color, val title: String, val detail: String)

/** El botón principal navegando: subir a un vehículo o dejar la bici. */
@Immutable
data class BoardButton(val label: String, @DrawableRes val icon: Int)

/** Lo que toca ahora, navegando. */
@Immutable
data class NavCard(
    val arrival: String,
    val remaining: String,
    val mode: LegMode,
    val instruction: String,
    val detail: String,
    /** Con la Bizi cogida: desde cuándo (el cronómetro corre solo) y lo que se lleva gastado. */
    val biziSince: Long? = null,
    val biziCost: String? = null,
    val board: BoardButton? = null,
    val stops: Timeline? = null,
)

/** La ruta elegida; [nav] solo navegando (con la posición ya calculada). */
@Immutable
data class RouteCard(
    val journey: Journey,
    val bizi: Map<String, BiziStation>,
    val destination: String,
    val navigating: Boolean,
    val locked: Boolean,
    val nav: NavCard?,
)

/** Las tarjetas de abajo del mapa; se enseña una: sitio, si no línea, si no ruta. */
@Stable
class MapCardsState {
    var picked by mutableStateOf<PickedCard?>(null)
    var line by mutableStateOf<LineCard?>(null)
    var route by mutableStateOf<RouteCard?>(null)

    /** Los pasos de la ruta, desplegados. */
    var stepsOpen by mutableStateOf(false)

    val routeShown: Boolean get() = route != null && picked == null && line == null
}

class MapCardsActions(
    val closePicked: () -> Unit = {},
    val pickedDirections: () -> Unit = {},
    val savePicked: () -> Unit = {},
    val pickedMore: () -> Unit = {},
    val closeLine: () -> Unit = {},
    val closeRoute: () -> Unit = {},
    val navigate: () -> Unit = {},
    val endNavigation: () -> Unit = {},
    val board: () -> Unit = {},
    val toggleSteps: () -> Unit = {},
)

@Composable
fun MapCards(state: MapCardsState, actions: MapCardsActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Shown(state.picked) { PickedCardView(it, actions) }
        Shown(state.line.takeIf { state.picked == null }) { LineCardView(it, actions) }
        Shown(state.route.takeIf { state.routeShown }) { RouteCardView(it, state.stepsOpen, actions) }
    }
}

/** Sube desde abajo al aparecer; se recuerda la última para que no se vacíe al irse. */
@Composable
private fun <T : Any> Shown(value: T?, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    AnimatedVisibility(
        value != null,
        enter = fadeIn() + slideInVertically { it / 3 } + expandVertically(expandFrom = Alignment.Bottom),
        exit = fadeOut() + slideOutVertically { it / 3 } + shrinkVertically(shrinkTowards = Alignment.Bottom),
    ) {
        last?.let { content(it) }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
    ) {
        Box(Modifier.animateContentSize()) { content() }
    }
}

@Composable
private fun CloseButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(DR.drawable.ic_close), contentDescription = stringResource(R.string.close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PickedCardView(card: PickedCard, actions: MapCardsActions) {
    Card {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 16.dp)) {
            Row {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(top = 4.dp),
                ) {
                    Text(card.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (card.detail.isNotEmpty()) {
                        Text(card.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    AnimatedVisibility(card.extra.isNotEmpty()) {
                        Text(card.extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                CloseButton(actions.closePicked)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp, end = 12.dp),
            ) {
                Button(
                    shapes = ButtonDefaults.shapes(),
                    onClick = actions.pickedDirections,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                ) {
                    ButtonContent(DR.drawable.ic_directions, stringResource(R.string.picked_directions))
                }
                if (card.canSave) {
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = actions.savePicked, modifier = Modifier.heightIn(min = 52.dp)) {
                        ButtonContent(DR.drawable.ic_bookmark, stringResource(R.string.picked_save))
                    }
                }
                FilledTonalIconButton(shapes = IconButtonDefaults.shapes(), onClick = actions.pickedMore, modifier = Modifier.size(52.dp)) {
                    Icon(painterResource(DR.drawable.ic_open_in_new), contentDescription = stringResource(R.string.picked_more))
                }
            }
        }
    }
}

@Composable
private fun ButtonContent(@DrawableRes icon: Int, text: String) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
    Text(text, modifier = Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LineCardView(card: LineCard, actions: MapCardsActions) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .background(card.color, RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp),
            ) {
                Text(card.line, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            ) {
                Text(card.title, style = MaterialTheme.typography.titleMedium)
                Text(card.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            CloseButton(actions.closeLine)
        }
    }
}

/**
 * La ruta: antes de salir, duración, tramos e "Iniciar" a lo ancho. Navegando, llegada
 * arriba, qué toca en grande y el botón de subir/dejar la bici; "Terminar" pequeño, que
 * siempre pregunta (y no sale con el móvil bloqueado).
 */
@Composable
private fun RouteCardView(card: RouteCard, stepsOpen: Boolean, actions: MapCardsActions) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val nav = card.nav.takeIf { card.navigating }
    Card {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(onClick = actions.toggleSteps),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp),
                ) {
                    Text(
                        nav?.arrival ?: JourneyTexts.duration(context, card.journey.durationMillis),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        nav?.remaining ?: JourneyTexts.times(context, card.journey),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!card.navigating && !card.locked) CloseButton(actions.closeRoute)
            }
            Column(Modifier.padding(end = 12.dp)) {
                if (nav != null) {
                    NavSection(nav, actions)
                } else if (!card.navigating) {
                    LegChips(card.journey, Modifier.padding(top = 10.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    if (!card.navigating) {
                        Button(
                            shapes = ButtonDefaults.shapes(),
                            onClick = actions.navigate,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                        ) {
                            ButtonContent(DR.drawable.ic_navigation, stringResource(R.string.nav_start))
                        }
                        Spacer(Modifier.size(8.dp))
                    }
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = actions.toggleSteps, modifier = Modifier.heightIn(min = 52.dp)) {
                        ButtonContent(if (stepsOpen) DR.drawable.ic_expand_less else DR.drawable.ic_expand_more, stringResource(R.string.route_steps))
                    }
                    if (card.navigating) {
                        Spacer(Modifier.weight(1f))
                        if (!card.locked) {
                            TextButton(shapes = ButtonDefaults.shapes(), onClick = actions.endNavigation) {
                                ButtonContent(DR.drawable.ic_close, stringResource(R.string.nav_stop))
                            }
                        }
                    }
                }
                if (stepsOpen) {
                    // Se desplaza dentro sin pasar de algo menos de media pantalla.
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.45f).dp
                    Column(
                        Modifier
                            .padding(top = 12.dp)
                            .heightIn(max = maxHeight)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        HorizontalDivider(Modifier.padding(bottom = 12.dp))
                        LegList(card.journey, card.bizi, card.destination)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavSection(nav: NavCard, actions: MapCardsActions) {
    Column(Modifier.padding(top = 12.dp)) {
        nav.biziSince?.let { BiziTimer(it, nav.biziCost) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .background(nav.mode.color(), CircleShape),
            ) {
                Icon(painterResource(nav.mode.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            ) {
                AnimatedContent(nav.instruction, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "instruction") {
                    Text(it, style = MaterialTheme.typography.titleLarge)
                }
                if (nav.detail.isNotEmpty()) {
                    Text(nav.detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        nav.board?.let { board ->
            Button(
                shapes = ButtonDefaults.shapes(),
                onClick = actions.board,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                ButtonContent(board.icon, board.label)
            }
        }
        nav.stops?.let { StopTimeline(it, nav.mode.color(), Modifier.padding(top = 12.dp)) }
    }
}

/** Cronómetro de la Bizi (segundo a segundo) y, a su lado, lo que se lleva gastado. */
@Composable
private fun BiziTimer(since: Long, cost: String?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val elapsed = DateUtils.formatElapsedTime(((now - since) / 1000).coerceAtLeast(0))
    val description = stringResource(R.string.nav_timer_description, elapsed, cost.orEmpty())
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(bottom = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Icon(painterResource(DR.drawable.ic_timer), contentDescription = null, tint = LegMode.BIZI.color(), modifier = Modifier.size(24.dp))
        Text(elapsed, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp))
        if (cost != null) {
            Text(cost, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
        }
    }
}
