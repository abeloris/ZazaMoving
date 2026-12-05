package es.zazamoving.data

import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import es.zazamoving.R

/**
 * Color de acento elegible. Cada uno es un overlay de tema con la paleta
 * Material 3 completa en claro y en oscuro (theme_colors.xml en values y values-night,
 * generados por tools/palettes.py). [seed] es la muestra que se pinta en ajustes.
 */
enum class ThemeColor(@StyleRes val overlay: Int?, @StringRes val label: Int, val seed: Long) {
    /** Material You: los colores del fondo de pantalla (Android 12+). Sin overlay propio. */
    WALLPAPER(null, R.string.color_wallpaper, 0),
    RED(R.style.ThemeOverlay_ZazaMoving_Color_Red, R.string.color_red, 0xFFC8102E),
    GREEN(R.style.ThemeOverlay_ZazaMoving_Color_Green, R.string.color_green, 0xFF0F6E56),
    BLUE(R.style.ThemeOverlay_ZazaMoving_Color_Blue, R.string.color_blue, 0xFF1565C0),
    PURPLE(R.style.ThemeOverlay_ZazaMoving_Color_Purple, R.string.color_purple, 0xFF6A1B9A),
    ORANGE(R.style.ThemeOverlay_ZazaMoving_Color_Orange, R.string.color_orange, 0xFFE65100),
    TEAL(R.style.ThemeOverlay_ZazaMoving_Color_Teal, R.string.color_teal, 0xFF00838F),
    PINK(R.style.ThemeOverlay_ZazaMoving_Color_Pink, R.string.color_pink, 0xFFAD1457),
    ;

    companion object {
        /** Rojo Zaragoza por defecto, y para cualquier valor desconocido. */
        fun fromName(name: String?): ThemeColor = entries.firstOrNull { it.name == name } ?: RED
    }
}
