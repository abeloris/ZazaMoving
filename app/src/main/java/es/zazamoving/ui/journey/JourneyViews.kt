package es.zazamoving.ui.journey

import android.content.Context
import android.graphics.Color
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import es.zazamoving.R
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.ui.JourneyTexts
import es.zazamoving.core.designsystem.R as DR

/** Color, icono y textos de los tramos para lo que aún es de vistas (capas del mapa, notificación). */
object JourneyViews {

    @ColorRes
    fun color(mode: LegMode): Int = when (mode) {
        LegMode.WALK -> R.color.leg_walk
        LegMode.BIZI -> R.color.mode_bizi
        LegMode.BUS -> R.color.mode_bus
        LegMode.TRAM -> R.color.mode_tram
        LegMode.OTHER -> R.color.leg_walk
    }

    @DrawableRes
    fun icon(mode: LegMode): Int = when (mode) {
        LegMode.WALK -> DR.drawable.ic_walk
        LegMode.BIZI -> DR.drawable.ic_bike
        LegMode.BUS, LegMode.OTHER -> DR.drawable.ic_bus
        LegMode.TRAM -> DR.drawable.ic_tram
    }

    fun time(context: Context, millis: Long): String = JourneyTexts.time(context, millis)

    fun duration(context: Context, millis: Long): String = JourneyTexts.duration(context, millis)

    fun times(context: Context, journey: Journey): String = JourneyTexts.times(context, journey)
}
