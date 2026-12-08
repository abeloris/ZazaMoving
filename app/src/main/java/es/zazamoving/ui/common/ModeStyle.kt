package es.zazamoving.ui.common

import android.content.res.ColorStateList
import android.graphics.Color
import android.widget.ImageView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import es.zazamoving.R
import es.zazamoving.core.transport.AvailabilityLevel
import es.zazamoving.core.transport.BiziAvailability
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TransportMode

/**
 * Color, icono y nombre de cada modo. Los colores están elegidos para que el blanco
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
        TransportMode.BIZI -> R.drawable.ic_bike
        TransportMode.BUS -> R.drawable.ic_bus
        TransportMode.TRAM -> R.drawable.ic_tram
    }

    /** Fondo de la insignia del modo: el bus cuadrado redondeado, como en el mapa; el resto, redondo. */
    @DrawableRes
    fun badgeShape(mode: TransportMode): Int =
        if (mode == TransportMode.BUS) R.drawable.bg_rounded_square else R.drawable.bg_circle

    /**
     * Insignia de una parada: forma y color del modo con el icono en blanco. Con
     * [riding] dado, una Bizi va del color de lo que queda (bicis, o anclajes si llevas una).
     */
    fun paintBadge(view: ImageView, stop: Stop, riding: Boolean? = null) {
        val tint = if (stop is BiziStation && riding != null) {
            availability(if (riding) BiziAvailability.forDocks(stop) else BiziAvailability.forBikes(stop))
        } else {
            color(stop.mode)
        }
        view.setImageResource(icon(stop.mode))
        view.setBackgroundResource(badgeShape(stop.mode))
        view.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(view.context, tint))
        view.imageTintList = ColorStateList.valueOf(Color.WHITE)
        view.contentDescription = view.context.getString(label(stop.mode))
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
