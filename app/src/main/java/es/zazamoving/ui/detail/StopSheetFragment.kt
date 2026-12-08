package es.zazamoving.ui.detail

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import es.zazamoving.R
import es.zazamoving.core.DataError
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.databinding.ItemAlertBinding
import es.zazamoving.databinding.ItemArrivalBinding
import es.zazamoving.databinding.SheetStopBinding
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.alerts.AlertSheetFragment
import es.zazamoving.ui.alerts.AlertViews
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import es.zazamoving.ui.map.MapFragment
import es.zazamoving.ui.places.PlacePoint
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.google.android.material.R as MR

/** Ficha de una parada: disponibilidad Bizi o próximos buses/tranvías, en directo. */
class StopSheetFragment : BottomSheetDialogFragment() {

    private var _binding: SheetStopBinding? = null
    private val binding get() = _binding!!

    private val key: StopKey by lazy {
        requireNotNull(StopKey.decode(requireArguments().getString(ARG_KEY).orEmpty())) { "clave de parada inválida" }
    }

    private val viewModel: StopDetailViewModel by viewModels {
        viewModelFactory { initializer { StopDetailViewModel(requireActivity().application, key) } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetStopBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.favourite.setOnClickListener { viewModel.toggleFavourite() }
        // Se actualiza sola cada 30 s; tocar la hora del dato lo hace ya.
        binding.footer.setOnClickListener { viewModel.refresh(force = true) }
        binding.alertsMore.setOnClickListener {
            dismiss()
            (activity as? MainActivity)?.showAlerts()
        }
        binding.directions.setOnClickListener { openDirections() }
        // "Ver en el mapa" sólo desde Cerca y Favoritos.
        binding.showOnMap.isVisible = parentFragment !is MapFragment
        binding.showOnMap.setOnClickListener {
            dismiss()
            (activity as? MainActivity)?.showOnMap(key.encode())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect { render(it) } }
                // Tiempos en directo mientras la ficha está abierta.
                while (true) {
                    viewModel.refresh()
                    delay(AUTO_REFRESH_MILLIS)
                }
            }
        }
    }

    private fun render(state: StopDetailState) {
        val binding = _binding ?: return
        val context = requireContext()
        val stop = state.stop ?: return

        ModeStyle.paintBadge(binding.modeBadge, stop)
        val modeColor = ContextCompat.getColor(context, ModeStyle.color(stop.mode))
        binding.title.text = stop.name
        binding.subtitle.text = if (stop is BiziStation) {
            getString(R.string.bizi_station_number, stop.number ?: "–")
        } else {
            Texts.summary(context, stop)
        }
        binding.favourite.setImageResource(if (state.favourite) R.drawable.ic_star else R.drawable.ic_star_border)
        binding.favourite.imageTintList = ColorStateList.valueOf(
            com.google.android.material.color.MaterialColors.getColor(
                binding.favourite,
                if (state.favourite) androidx.appcompat.R.attr.colorPrimary else MR.attr.colorOnSurfaceVariant,
            ),
        )
        binding.favourite.contentDescription =
            getString(if (state.favourite) R.string.favourite_remove else R.string.favourite_add)

        binding.progress.isInvisible = !state.loadingArrivals
        renderLines(stop)
        renderAlerts(state)

        if (stop is BiziStation) {
            binding.biziSection.isVisible = true
            binding.arrivalsSection.isVisible = false
            val number = NumberFormat.getIntegerInstance()
            binding.bikesCount.text = number.format(stop.bikesAvailable)
            binding.docksCount.text = number.format(stop.docksAvailable)
            binding.biziState.text = if (stop.inService) {
                resources.getQuantityString(R.plurals.bizi_total_docks, stop.totalDocks, stop.totalDocks)
            } else {
                getString(R.string.bizi_out_of_service)
            }
            binding.footer.text = listOfNotNull(
                stop.lastUpdated?.let { getString(R.string.bizi_last_update, it.substringAfter('T').take(5)) },
                state.arrivalsError?.let { Texts.error(context, it) },
            ).joinToString(" · ")
            return
        }

        binding.biziSection.isVisible = false
        binding.arrivalsSection.isVisible = true
        val live = state.arrivals
        binding.arrivalsList.removeAllViews()
        val sorted = live?.sorted().orEmpty()
        sorted.forEachIndexed { index, arrival ->
            val row = ItemArrivalBinding.inflate(layoutInflater, binding.arrivalsList, true)
            // Filas juntas en una tarjeta; la primera llegada, la que importa, con la hora más grande.
            row.root.background = row.root.groupedBackground(index == 0, index == sorted.lastIndex, outer = 20f, inner = 4f, MR.attr.colorSurfaceContainerHigh)
            (row.root.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index == 0) 0 else context.dp(2f)
            if (index == 0) row.time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, FIRST_TIME_SP)
            row.line.text = arrival.line
            row.line.backgroundTintList = ColorStateList.valueOf(modeColor)
            row.line.setTextColor(Color.WHITE)
            row.destination.text = arrival.destination
            row.time.text = Texts.estimate(context, arrival.estimate)
            row.accessible.isVisible = arrival.accessible == true
            if (stop is BusStop && !stop.isRural && arrival.line.isNotEmpty()) {
                row.root.setOnClickListener { showLine(arrival.line) }
                row.root.contentDescription = getString(R.string.line_show_route, arrival.line)
            }
        }
        // "Sin tiempos" no es un fallo de la app: va donde irían las llegadas, no al pie.
        val noTimes = state.arrivalsError as? DataError.NoLiveTimes
        binding.arrivalsEmpty.isVisible = noTimes != null || (live != null && live.arrivals.isEmpty())
        binding.arrivalsEmpty.text = noTimes?.let { Texts.error(context, it) } ?: getString(R.string.arrivals_empty)
        binding.messages.isVisible = !live?.messages.isNullOrEmpty()
        binding.messages.text = live?.messages?.joinToString("\n") { "• $it" }

        // Sólo cuándo es el dato (y si falla, qué pasa); de dónde viene va en "Diagnóstico de conexión".
        binding.footer.text = listOfNotNull(
            // Horario de respaldo (Transitous): que se sepa que no es la posición real del tranvía.
            getString(R.string.tram_schedule_note).takeIf { live?.source?.isSchedule == true && live.arrivals.isNotEmpty() },
            state.arrivalsError?.takeIf { noTimes == null }?.let { Texts.error(context, it) },
            state.arrivalsFetchedAt?.let {
                getString(R.string.updated_at, DateFormat.getTimeFormat(context).format(Date(it)))
            },
        ).joinToString(" · ")
    }

    /** Las líneas del poste como etiquetas que se tocan (sólo cambia si cambian las líneas). */
    private fun renderLines(stop: Stop) {
        val binding = _binding ?: return
        val lines = (stop as? BusStop)?.lines.orEmpty()
        binding.linesRow.isVisible = lines.isNotEmpty()
        if (binding.lines.tag == lines) return
        binding.lines.tag = lines
        binding.lines.removeAllViews()
        val tint = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), ModeStyle.color(stop.mode)))
        lines.forEach { line ->
            val tag = layoutInflater.inflate(R.layout.item_line_tag, binding.lines, false) as TextView
            tag.text = line
            tag.backgroundTintList = tint
            // Más grande que en los avisos: aquí es un botón.
            tag.minWidth = requireContext().dp(40f)
            tag.minHeight = requireContext().dp(32f)
            tag.contentDescription = getString(R.string.line_show_route, line)
            tag.foreground = requireContext().obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                .run { getDrawable(0).also { recycle() } }
            tag.setOnClickListener { showLine(line) }
            binding.lines.addView(tag)
        }
    }

    /** Cierra la ficha y enseña el recorrido de [line] en el mapa. */
    private fun showLine(line: String) {
        dismiss()
        (activity as? MainActivity)?.showLine(line)
    }

    /** Avisos de la parada: los primeros, y un enlace a la pestaña si hay más. */
    private fun renderAlerts(state: StopDetailState) {
        val binding = _binding ?: return
        val stop = state.stop
        binding.alertsSection.isVisible = state.alerts.isNotEmpty()
        binding.alertsList.removeAllViews()
        val shown = state.alerts.take(MAX_ALERTS)
        val now = System.currentTimeMillis()
        shown.forEachIndexed { index, alert ->
            val row = ItemAlertBinding.inflate(layoutInflater, binding.alertsList, true)
            AlertViews.bind(row, AlertViews.card(requireContext(), alert, now, stop?.lines.orEmpty().toSet()))
            row.root.background = row.root.groupedBackground(index == 0, index == shown.lastIndex, outer = 16f, inner = 4f, MR.attr.colorSurfaceContainerHigh)
            (row.root.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index == 0) 0 else requireContext().dp(2f)
            row.root.setOnClickListener { AlertSheetFragment.show(childFragmentManager, alert.id) }
        }
        binding.alertsMore.isVisible = state.alerts.size > shown.size
    }

    /** Abre el planificador con esta parada de destino. */
    private fun openDirections() {
        val stop = viewModel.state.value.stop ?: return
        val detail = Texts.summary(requireContext(), stop)
        dismiss()
        (activity as? MainActivity)?.openJourney(to = PlacePoint(stop.name, detail, stop.position))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_KEY = "stop_key"
        private const val TAG = "stop_sheet"
        private const val AUTO_REFRESH_MILLIS = 30_000L
        private const val MAX_ALERTS = 3
        private const val FIRST_TIME_SP = 22f

        fun show(manager: FragmentManager, key: StopKey) {
            (manager.findFragmentByTag(TAG) as? StopSheetFragment)?.dismissAllowingStateLoss()
            StopSheetFragment().apply { arguments = Bundle().apply { putString(ARG_KEY, key.encode()) } }.show(manager, TAG)
        }
    }
}
