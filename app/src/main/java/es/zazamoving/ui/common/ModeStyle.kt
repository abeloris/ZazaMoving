package es.zazamoving.ui.common

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import es.zazamoving.R
import es.zazamoving.core.transport.AvailabilityLevel
import es.zazamoving.core.transport.TransportMode

/**
 * Color, icono y nombre de cada modo, en un único sitio. Encima de cualquiera
 * de estos colores, iconos y números van siempre en blanco: los tonos de
 * colors.xml (claro) y values-night (oscuro) están elegidos para que el blanco
 * se lea en todos (contraste de 3:1 o más).
 */
object ModeStyle {
    @ColorRes
    fun color(mode: TransportMode): Int = when (mode) {
        TransportMode.BIZI -> R.color.mode_bizi
        TransportMode.BUS -> R.color.mode_bus
        TransportMode.TRAM -> R.color.mode_tram
    }

    @DrawableRes
    fun icon(mode: TransportMode): Int = when (mode) {
        TransportMode.BIZI -> R.drawable.ic_bike
        TransportMode.BUS -> R.drawable.ic_bus
        TransportMode.TRAM -> R.drawable.ic_tram
    }

    @StringRes
    fun label(mode: TransportMode): Int = when (mode) {
        TransportMode.BIZI -> R.string.mode_bizi
        TransportMode.BUS -> R.string.mode_bus
        TransportMode.TRAM -> R.string.mode_tram
    }

    @ColorRes
    fun availability(level: AvailabilityLevel): Int = when (level) {
        AvailabilityLevel.OUT_OF_SERVICE -> R.color.availability_off
        AvailabilityLevel.NONE -> R.color.availability_none
        AvailabilityLevel.LOW -> R.color.availability_low
        AvailabilityLevel.GOOD -> R.color.availability_good
    }
}
