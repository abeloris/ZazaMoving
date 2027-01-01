package es.zazamoving.ui.common

import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.core.designsystem.theme.zazaColorScheme

/** Utilidades de vistas que comparten varias pantallas. */

val Context.isNightMode: Boolean
    get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

/** Los colores del tema elegido (los mismos que en Compose), para el mapa. */
val Context.colorScheme: ColorScheme
    get() = (applicationContext as ZazaMovingApplication).startup.let { zazaColorScheme(this, it.color, isNightMode, it.pureBlack) }

/** Un color del tema como entero ARGB, p. ej. `scheme.argb { surfaceContainer }`. */
fun ColorScheme.argb(pick: (ColorScheme) -> Color): Int = pick(this).toArgb()
