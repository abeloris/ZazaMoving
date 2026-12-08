package es.zazamoving.ui.map

import android.content.res.ColorStateList
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import es.zazamoving.R
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.databinding.FragmentMapBinding
import es.zazamoving.navigation.NavExtras
import es.zazamoving.navigation.NavTexts
import es.zazamoving.ui.ShownJourney
import es.zazamoving.ui.journey.JourneyViews

/** La parte de navegación de la tarjeta de la ruta: botón Iniciar/Terminar, qué toca ahora y las paradas que faltan. */
object NavigationCard {
    /** El botón de la tarjeta: subir a un vehículo (tramo [legIndex]) o dejar la bici. */
    sealed interface BoardAction {
        data class Board(val legIndex: Int, val mode: LegMode) : BoardAction
        data object LeaveBike : BoardAction
    }

    /**
     * Navegando: llegada arriba, qué toca en grande y el botón de subir/dejar la bici a
     * lo ancho; "Terminar" pequeño y con pregunta (no sale con el móvil bloqueado).
     */
    fun render(
        binding: FragmentMapBinding,
        shown: ShownJourney?,
        now: NavProgress?,
        bizi: Map<String, BiziStation>,
        extras: NavExtras,
        action: BoardAction?,
        locked: Boolean,
    ) {
        val navigating = shown?.navigating == true
        binding.journeyNavigate.isVisible = !navigating
        binding.journeySpacer.isVisible = navigating
        binding.journeyEnd.isVisible = navigating && !locked
        binding.journeyClose.isVisible = !navigating && !locked
        binding.journeyChips.isVisible = !navigating
        binding.navSection.isVisible = navigating && now != null
        renderTimer(binding, extras.onboard?.takeIf { navigating && it.mode == LegMode.BIZI }?.sinceMillis, null)
        if (shown == null || !navigating || now == null) return
        val context = binding.root.context
        val text = NavTexts.describe(context, shown, now, bizi, extras) ?: return
        binding.journeyDuration.text = NavTexts.arrival(context, text)
        binding.journeyTimes.text = NavTexts.remaining(context, text, extras.nowMillis)
        binding.navMode.setImageResource(JourneyViews.icon(text.mode))
        binding.navMode.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, JourneyViews.color(text.mode)))
        binding.navInstruction.text = text.instruction
        binding.navDetail.text = text.details.joinToString(" · ")
        renderTimer(binding, extras.onboard?.takeIf { it.mode == LegMode.BIZI }?.sinceMillis, text.biziCost)
        renderAction(binding, action)
        StopTimeline.render(binding.navStops, shown.journey.legs.getOrNull(now.legIndex), now)
    }

    /**
     * Cronómetro de la Bizi: corre solo (segundo a segundo) desde [since];
     * a su lado, lo que se lleva gastado. Oculto y parado sin bici cogida.
     */
    private fun renderTimer(binding: FragmentMapBinding, since: Long?, cost: String?) {
        val chronometer = binding.navChronometer
        binding.navTimer.isVisible = since != null
        if (since == null) {
            chronometer.stop()
            chronometer.tag = null
            return
        }
        if (chronometer.tag != since) {
            chronometer.tag = since
            chronometer.base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - since)
            chronometer.start()
        }
        if (cost != null) binding.navTimerCost.text = cost
        binding.navTimer.contentDescription = binding.root.context.getString(R.string.nav_timer_description, chronometer.text, binding.navTimerCost.text)
    }

    private fun renderAction(binding: FragmentMapBinding, action: BoardAction?) {
        val button = binding.navBoard
        button.isVisible = action != null
        when (action) {
            null -> Unit
            BoardAction.LeaveBike -> {
                button.setText(R.string.nav_leave_bike)
                button.setIconResource(R.drawable.ic_parking)
            }
            is BoardAction.Board -> {
                button.setText(
                    when (action.mode) {
                        LegMode.BIZI -> R.string.nav_board_bike
                        LegMode.TRAM -> R.string.nav_board_tram
                        else -> R.string.nav_board_bus
                    },
                )
                button.setIconResource(JourneyViews.icon(action.mode))
            }
        }
    }
}
