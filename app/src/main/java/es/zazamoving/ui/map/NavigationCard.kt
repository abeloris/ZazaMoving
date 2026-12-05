package es.zazamoving.ui.map

import android.graphics.Typeface
import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.databinding.FragmentMapBinding
import es.zazamoving.navigation.NavExtras
import es.zazamoving.navigation.NavTexts
import es.zazamoving.ui.ShownJourney
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.journey.JourneyViews
import com.google.android.material.R as MR

/** La parte de navegación de la tarjeta de la ruta: botón Iniciar/Terminar, qué toca ahora y las paradas que faltan. */
object NavigationCard {
    private const val MAX_STOPS = 6

    /** El botón de la tarjeta: subir a un vehículo (tramo [legIndex]) o dejar la bici. */
    sealed interface BoardAction {
        data class Board(val legIndex: Int, val mode: LegMode) : BoardAction
        data object LeaveBike : BoardAction
    }

    fun render(
        binding: FragmentMapBinding,
        shown: ShownJourney?,
        now: NavProgress?,
        bizi: Map<String, BiziStation>,
        extras: NavExtras,
        action: BoardAction?,
    ) {
        val navigating = shown?.navigating == true
        binding.journeyNavigate.setText(if (navigating) R.string.nav_stop else R.string.nav_start)
        binding.journeyNavigate.setIconResource(if (navigating) R.drawable.ic_close else R.drawable.ic_navigation)
        binding.navSection.isVisible = navigating && now != null
        renderTimer(binding, extras.onboard?.takeIf { navigating && it.mode == LegMode.BIZI }?.sinceMillis, null)
        if (shown == null || !navigating || now == null) return
        val text = NavTexts.describe(binding.root.context, shown, now, bizi, extras) ?: return
        binding.navInstruction.text = text.instruction
        binding.navDetail.text = text.details.joinToString(" · ")
        renderTimer(binding, extras.onboard?.takeIf { it.mode == LegMode.BIZI }?.sinceMillis, text.biziCost)
        renderAction(binding, action)
        renderStops(binding.navStops, now)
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

    /** Las paradas que faltan, la próxima resaltada y la de bajada al final (como en la pantalla del bus). */
    private fun renderStops(list: LinearLayout, now: NavProgress) {
        val stops = now.upcomingStops
        list.removeAllViews()
        list.isVisible = stops.isNotEmpty() && (now.phase == NavPhase.RIDING || now.phase == NavPhase.WAITING)
        if (!list.isVisible) return
        val context = list.context
        val accent = MaterialColors.getColor(list, androidx.appcompat.R.attr.colorPrimary)
        val muted = MaterialColors.getColor(list, MR.attr.colorOnSurfaceVariant)
        fun row(text: String, color: Int, bold: Boolean) = list.addView(
            TextView(context).apply {
                this.text = context.getString(R.string.nav_stop_row, text)
                setTextAppearance(MR.style.TextAppearance_Material3_BodyMedium)
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(0, context.dp(2f), 0, context.dp(2f))
            },
        )
        // Con muchas, las primeras, cuántas faltan en medio y la de bajada.
        val head = if (stops.size > MAX_STOPS) stops.take(MAX_STOPS - 1) else stops.dropLast(1)
        val hidden = stops.size - 1 - head.size
        head.forEachIndexed { index, stop ->
            val next = index == 0 && now.phase == NavPhase.RIDING
            row(if (next) context.getString(R.string.nav_next_stop) + " · " + stop.name else stop.name, if (next) accent else muted, next)
        }
        if (hidden > 0) row(context.resources.getQuantityString(R.plurals.nav_more_stops, hidden, hidden), muted, false)
        row(context.getString(R.string.nav_get_off) + " · " + stops.last().name, accent, true)
    }
}
