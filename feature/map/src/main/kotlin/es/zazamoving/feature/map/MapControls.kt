package es.zazamoving.feature.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.theme.ZazaTheme
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.color
import es.zazamoving.core.designsystem.R as DR

/** Un botón de la columna de ubicaciones: un sitio, una carpeta, "ver todas" o volver. */
@Immutable
data class PlaceButton(
    val key: String,
    @DrawableRes val icon: Int,
    val label: String,
    val kind: Kind,
    val onClick: () -> Unit,
) {
    enum class Kind { PLACE, FOLDER, BACK }
}

/** Lo que enseñan los botones de abajo del mapa; lo rellenan MapController y PlacesControl. */
@Stable
class MapControlsState {
    /** En la pantalla de bloqueo: ni botón de ubicaciones ni ubicaciones a la vista. */
    var placesHidden by mutableStateOf(false)

    /** "Ubicaciones como botones": el botón pliega y despliega la columna. */
    var placesAsButtons by mutableStateOf(false)
    var placesExpanded by mutableStateOf(false)

    /** La lista de ubicaciones está abierta (el botón se ve "pulsado"). */
    var placesListOpen by mutableStateOf(false)
    var placeButtons by mutableStateOf(emptyList<PlaceButton>())

    /** Carpeta abierta en la columna ("" = arriba): al cambiar, los botones vuelven a salir. */
    var placesPage by mutableStateOf("")

    var riding by mutableStateOf(false)
    var headingMode by mutableStateOf(false)

    /** Giro del mapa, para la aguja (se lee solo al dibujar: moverlo no recompone). */
    var bearing by mutableFloatStateOf(0f)
    var rotated by mutableStateOf(false)

    /** Si el mapa está centrado en tu posición (punto lleno) o no (mira vacía). */
    var centred by mutableStateOf(false)
}

class MapControlsActions(
    val places: () -> Unit = {},
    val riding: () -> Unit = {},
    val compass: () -> Unit = {},
    val locate: () -> Unit = {},
)

/**
 * De arriba abajo: las ubicaciones, el interruptor bici / P y la barra con lo que mueve la
 * cámara (brújula y "Mi ubicación", a mano del pulgar).
 */
@Composable
fun MapControls(state: MapControlsState, actions: MapControlsActions, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(end = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!state.placesHidden) {
            PlaceColumn(state)
            PlacesButton(state, actions.places)
        }
        RidingSwitch(state.riding, actions.riding)
        Surface(shape = CircleShape, color = ZazaTheme.colors.mapControl, shadowElevation = 3.dp) {
            Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Compass(state, actions.compass)
                Locate(state.centred, actions.locate)
            }
        }
    }
}

/** Hasta cinco botones a la vista; con más, la columna se desplaza. Salen del botón de abajo, uno tras otro. */
@Composable
private fun PlaceColumn(state: MapControlsState) {
    val shown = state.placesAsButtons && state.placesExpanded && state.placeButtons.isNotEmpty()
    AnimatedVisibility(shown, enter = fadeIn(tween(120)), exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 4 }) {
        key(state.placesPage) {
            val buttons = state.placeButtons
            Column(
                Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                    // Hueco para las sombras: el desplazamiento las recorta.
                    .padding(start = 8.dp, top = 8.dp, end = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                buttons.forEachIndexed { index, button ->
                    val fromBottom = buttons.size - 1 - index
                    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
                    AnimatedVisibility(
                        visible,
                        enter = fadeIn(tween(160, delayMillis = fromBottom * 35)) +
                            scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy), initialScale = 0.4f) +
                            slideInVertically(tween(220, delayMillis = fromBottom * 35)) { it / 2 },
                        exit = fadeOut() + scaleOut(targetScale = 0.4f),
                    ) {
                        PlaceButtonView(button)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceButtonView(button: PlaceButton) {
    val (background, tint) = when (button.kind) {
        PlaceButton.Kind.PLACE -> ZazaTheme.colors.mapControl to MaterialTheme.colorScheme.primary
        PlaceButton.Kind.FOLDER -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        PlaceButton.Kind.BACK -> ZazaTheme.colors.mapControl to MaterialTheme.colorScheme.onSurfaceVariant
    }
    // Mantener pulsado enseña el nombre.
    Tip(button.label) {
        RoundButton(button.icon, button.label, background, tint, onClick = button.onClick, shadow = 3.dp)
    }
}

@Composable
private fun PlacesButton(state: MapControlsState, onClick: () -> Unit) {
    val expandable = state.placesAsButtons && state.placeButtons.isNotEmpty()
    val expanded = expandable && state.placesExpanded
    val open = expanded || state.placesListOpen
    val label = stringResource(
        when {
            !expandable -> R.string.saved_places
            expanded -> R.string.places_collapse
            else -> R.string.places_expand
        },
    )
    Tip(label) {
        Surface(
            onClick = onClick,
            shape = ButtonShape,
            color = if (open) MaterialTheme.colorScheme.secondaryContainer else ZazaTheme.colors.mapControl,
            contentColor = if (open) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            shadowElevation = 3.dp,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = label },
        ) {
            AnimatedContent(expanded, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)) togetherWith fadeOut() }, label = "places") { down ->
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (down) DR.drawable.ic_expand_more else DR.drawable.ic_bookmark), contentDescription = null)
                }
            }
        }
    }
}

/**
 * Bici / P: las Bizi cuentan bicis (para coger una) o anclajes libres (para dejarla). El
 * círculo del color del tema se desliza detrás del icono activo.
 */
@Composable
private fun RidingSwitch(riding: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (riding) R.string.riding_on else R.string.riding_off)
    val thumb by animateDpAsState(if (riding) 44.dp else 4.dp, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow), label = "thumb")
    val on = MaterialTheme.colorScheme.onPrimary
    val off = MaterialTheme.colorScheme.onSurfaceVariant
    Tip(label) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = ZazaTheme.colors.mapControl,
            shadowElevation = 3.dp,
            modifier = Modifier
                .size(width = 88.dp, height = 48.dp)
                .semantics {
                    contentDescription = label
                    role = Role.Switch
                },
        ) {
            Box {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = thumb)
                        .size(40.dp),
                ) {}
                Icon(
                    painterResource(DR.drawable.ic_place_pedal_bike),
                    contentDescription = null,
                    tint = if (riding) off else on,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 14.dp)
                        .size(20.dp),
                )
                Icon(
                    painterResource(DR.drawable.ic_parking),
                    contentDescription = null,
                    tint = if (riding) on else off,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                        .size(20.dp),
                )
            }
        }
    }
}

/** Brújula: la aguja señala el norte; orientado con el móvil, fondo del tema y flecha de navegación. */
@Composable
private fun Compass(state: MapControlsState, onClick: () -> Unit) {
    val label = stringResource(if (state.headingMode || state.rotated) R.string.map_north_up else R.string.map_follow_heading)
    val heading = state.headingMode
    Tip(label) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (heading) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = label },
        ) {
            AnimatedContent(heading, transitionSpec = { scaleIn(initialScale = 0.7f) + fadeIn() togetherWith fadeOut() }, label = "compass") { on ->
                Box(contentAlignment = Alignment.Center) {
                    if (on) {
                        Icon(painterResource(DR.drawable.ic_navigation), contentDescription = null)
                    } else {
                        Needle(state)
                    }
                }
            }
        }
    }
}

@Composable
private fun Needle(state: MapControlsState) {
    val north = TransportMode.BUS.color()
    val south = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        Modifier
            .size(24.dp)
            .graphicsLayer { rotationZ = -state.bearing },
    ) {
        val w = size.width
        val h = size.height
        fun triangle(tip: Float) = Path().apply {
            moveTo(w / 2, tip)
            lineTo(w * 0.7f, h / 2)
            lineTo(w * 0.3f, h / 2)
            close()
        }
        drawPath(triangle(h * 0.1f), north)
        drawPath(triangle(h * 0.9f), south)
        drawCircle(Color.White, radius = w * 0.06f, center = Offset(w / 2, h / 2))
    }
}

/** "Mi ubicación", siempre rellena del color del tema: el icono dice si estás centrado. */
@Composable
private fun Locate(centred: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.locate_me)
    val status = stringResource(if (centred) R.string.locate_state_here else R.string.locate_state_away)
    Tip(label) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = status
                },
        ) {
            AnimatedContent(centred, transitionSpec = { scaleIn(initialScale = 0.8f) + fadeIn() togetherWith fadeOut() }, label = "locate") { here ->
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (here) DR.drawable.ic_my_location else DR.drawable.ic_location_searching), contentDescription = null)
                }
            }
        }
    }
}

/** Botones sueltos del mapa: cuadrados redondeados, como los botones flotantes de Material 3 Expressive. */
private val ButtonShape = RoundedCornerShape(16.dp)

@Composable
private fun RoundButton(@DrawableRes icon: Int, label: String, background: Color, tint: Color, onClick: () -> Unit, shadow: Dp) {
    Surface(
        onClick = onClick,
        shape = ButtonShape,
        color = background,
        contentColor = tint,
        shadowElevation = shadow,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon), contentDescription = null) }
    }
}

/** El nombre al mantener pulsado, a la izquierda (los botones van pegados al borde derecho). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tip(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Left),
        tooltip = { PlainTooltip { Text(text) } },
        state = rememberTooltipState(),
        content = content,
    )
}
