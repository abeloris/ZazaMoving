package es.zazamoving.core.designsystem.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import es.zazamoving.core.settings.ThemeColor
import es.zazamoving.core.settings.ThemeMode

/**
 * Tema de ZazaMoving: Material 3 Expressive con el color elegido en ajustes (paletas
 * de tools/palettes.py) o, con "fondo de pantalla", los colores dinámicos del sistema
 * (Android 12+; antes, el rojo).
 */
@Composable
fun ZazaMovingTheme(
    color: ThemeColor = ThemeColor.RED,
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = zazaColorScheme(LocalContext.current, color, darkTheme, pureBlack)
    val base = if (darkTheme) DarkZazaColors else LightZazaColors
    // Los controles del mapa, del mismo color que la barra de pestañas (en negro puro, algo más claros
    // para que se distingan de la tierra negra).
    val zaza = base.copy(mapControl = if (pureBlack && darkTheme) scheme.surfaceContainerHigh else scheme.surfaceContainer)
    CompositionLocalProvider(LocalZazaColors provides zaza) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = ZazaTypography,
            shapes = ZazaShapes,
            content = content,
        )
    }
}

/**
 * Los colores del tema, también para lo que se pinta fuera de Compose (el mapa). Con
 * [pureBlack] (y oscuro), fondos y hojas en negro y el resto de superficies casi negras.
 */
fun zazaColorScheme(context: Context, color: ThemeColor, dark: Boolean, pureBlack: Boolean = false): ColorScheme {
    val scheme = baseScheme(context, color, dark)
    return if (dark && pureBlack) scheme.toPureBlack() else scheme
}

/** Negro puro: lo que hace de fondo, negro; las tarjetas y barras, un poco por encima para distinguirse. */
private fun ColorScheme.toPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = lerp(surfaceContainer, Color.Black, 0.6f),
    surfaceContainerHigh = lerp(surfaceContainerHigh, Color.Black, 0.45f),
    surfaceContainerHighest = lerp(surfaceContainerHighest, Color.Black, 0.3f),
    surfaceBright = lerp(surfaceBright, Color.Black, 0.3f),
)

/** Si es el tema de negro puro (el mapa pone entonces la tierra en negro). */
val ColorScheme.isPureBlack: Boolean get() = surface == Color.Black

private fun baseScheme(context: Context, color: ThemeColor, dark: Boolean): ColorScheme {
    if (color == ThemeColor.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return when (color) {
        ThemeColor.WALLPAPER, ThemeColor.RED -> if (dark) RedDark else RedLight
        ThemeColor.GREEN -> if (dark) GreenDark else GreenLight
        ThemeColor.BLUE -> if (dark) BlueDark else BlueLight
        ThemeColor.PURPLE -> if (dark) PurpleDark else PurpleLight
        ThemeColor.ORANGE -> if (dark) OrangeDark else OrangeLight
        ThemeColor.TEAL -> if (dark) TealDark else TealLight
        ThemeColor.PINK -> if (dark) PinkDark else PinkLight
    }
}

/** Si el tema de la app es oscuro, según el ajuste y el del teléfono. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Acceso a los colores propios: `ZazaTheme.colors.bus`. */
object ZazaTheme {
    val colors: ZazaColors
        @Composable @ReadOnlyComposable
        get() = LocalZazaColors.current
}
