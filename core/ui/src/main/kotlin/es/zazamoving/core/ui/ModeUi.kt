package es.zazamoving.core.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.ChipRow
import es.zazamoving.core.designsystem.theme.ZazaTheme
import es.zazamoving.core.transport.AvailabilityLevel
import es.zazamoving.core.transport.BiziAvailability
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.designsystem.R as DR

/** Color de cada modo; encima se lee el blanco (3:1 o más) en claro y en oscuro. */
@Composable
fun TransportMode.color(): Color = when (this) {
    TransportMode.BIZI -> ZazaTheme.colors.bizi
    TransportMode.BUS -> ZazaTheme.colors.bus
    TransportMode.TRAM -> ZazaTheme.colors.tram
}

@get:DrawableRes
val TransportMode.icon: Int
    get() = when (this) {
        TransportMode.BIZI -> DR.drawable.ic_bike
        TransportMode.BUS -> DR.drawable.ic_bus
        TransportMode.TRAM -> DR.drawable.ic_tram
    }

@get:StringRes
val TransportMode.label: Int
    get() = when (this) {
        TransportMode.BIZI -> R.string.mode_bizi
        TransportMode.BUS -> R.string.mode_bus
        TransportMode.TRAM -> R.string.mode_tram
    }

/** El bus cuadrado redondeado, como en el mapa; el resto, redondo (no depender del rojo y el verde). */
fun TransportMode.badgeShape(size: Dp): Shape =
    if (this == TransportMode.BUS) RoundedCornerShape(size * 0.275f) else CircleShape

@Composable
fun AvailabilityLevel.color(): Color = when (this) {
    AvailabilityLevel.OUT_OF_SERVICE -> ZazaTheme.colors.availabilityOff
    AvailabilityLevel.NONE -> ZazaTheme.colors.availabilityNone
    AvailabilityLevel.LOW -> ZazaTheme.colors.availabilityLow
    AvailabilityLevel.GOOD -> ZazaTheme.colors.availabilityGood
}

/** Insignia de un modo: su forma y su color (o [color]) con el icono en blanco. */
@Composable
fun ModeBadge(mode: TransportMode, modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = mode.color()) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .background(color, mode.badgeShape(size)),
    ) {
        Icon(painterResource(mode.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(size - 16.dp))
    }
}

/** Insignia de una parada; una Bizi va del color de lo que queda (bicis, o anclajes si llevas una). */
@Composable
fun StopBadge(stop: Stop, riding: Boolean, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val color = if (stop is BiziStation) {
        (if (riding) BiziAvailability.forDocks(stop) else BiziAvailability.forBikes(stop)).color()
    } else {
        stop.mode.color()
    }
    ModeBadge(stop.mode, modifier, size, color)
}

/**
 * Filtros Bizi / Bus / Tranvía (Cerca y mapa): icono siempre del color del modo; activo,
 * fondo con un tinte suave (~22 %); inactivo, solo borde y el icono apagado.
 */
@Composable
fun ModeFilters(
    visible: Set<TransportMode>,
    onChange: (TransportMode, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = CardSidePadding,
    /** Fondo de los apagados (en el mapa, opaco para que se lean). */
    offColor: Color = Color.Transparent,
) {
    ChipRow(modifier, horizontalPadding) {
        TransportMode.entries.forEach { mode ->
            val on = mode in visible
            val color = mode.color()
            FilterChip(
                selected = on,
                onClick = { onChange(mode, !on) },
                label = { Text(stringResource(mode.label)) },
                leadingIcon = {
                    Icon(
                        painterResource(mode.icon),
                        contentDescription = null,
                        tint = if (on) color else color.copy(alpha = 0.6f),
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = color.copy(alpha = 0.22f).compositeOver(MaterialTheme.colorScheme.surface),
                    containerColor = offColor,
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

/** Insignia de una línea ("32", "Ci1", "L1") en el color del modo, con el número en blanco. */
@Composable
fun LineBadge(text: String, color: Color, modifier: Modifier = Modifier, large: Boolean = false) {
    Text(
        text = text,
        style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = modifier
            .background(color, RoundedCornerShape(6.dp))
            .defaultMinSize(minWidth = if (large) 36.dp else 28.dp)
            .padding(horizontal = 6.dp, vertical = if (large) 2.dp else 1.dp),
    )
}
