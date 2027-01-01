package es.zazamoving.core.ui

import androidx.annotation.StringRes
import es.zazamoving.core.settings.ThemeColor

/** Nombre de cada color en ajustes. */
@get:StringRes
val ThemeColor.label: Int
    get() = when (this) {
        ThemeColor.WALLPAPER -> R.string.color_wallpaper
        ThemeColor.RED -> R.string.color_red
        ThemeColor.GREEN -> R.string.color_green
        ThemeColor.BLUE -> R.string.color_blue
        ThemeColor.PURPLE -> R.string.color_purple
        ThemeColor.ORANGE -> R.string.color_orange
        ThemeColor.TEAL -> R.string.color_teal
        ThemeColor.PINK -> R.string.color_pink
    }
