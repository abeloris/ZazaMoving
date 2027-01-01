package es.zazamoving.ui.common

import android.graphics.Color
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import es.zazamoving.R
import es.zazamoving.core.transport.AvailabilityLevel
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.designsystem.R as DR

/**
 * Color e icono de cada modo y colores de disponibilidad, para lo que aún es de vistas (capas del mapa, widget). Los colores están elegidos para que el blanco
 * encima se lea (contraste 3:1 o más) en claro y en oscuro.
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
        TransportMode.BIZI -> DR.drawable.ic_bike
        TransportMode.BUS -> DR.drawable.ic_bus
        TransportMode.TRAM -> DR.drawable.ic_tram
    }

    @ColorRes
    fun availability(level: AvailabilityLevel): Int = when (level) {
        AvailabilityLevel.OUT_OF_SERVICE -> R.color.availability_off
        AvailabilityLevel.NONE -> R.color.availability_none
        AvailabilityLevel.LOW -> R.color.availability_low
        AvailabilityLevel.GOOD -> R.color.availability_good
    }
}
