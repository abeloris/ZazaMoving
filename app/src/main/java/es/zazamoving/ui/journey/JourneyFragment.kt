package es.zazamoving.ui.journey

import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import es.zazamoving.R
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyFilter
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.biziByNumber
import es.zazamoving.databinding.FragmentJourneyBinding
import es.zazamoving.databinding.ItemJourneyBinding
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.TRANSITOUS_SOURCES_URL
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.openUrl
import es.zazamoving.ui.common.showAnimated
import es.zazamoving.ui.places.PlacePoint
import java.util.Calendar
import kotlinx.coroutines.launch

/**
 * Planificador: origen, destino, hora y las opciones de bus/tranvía y de Bizi
 * mezcladas por hora de llegada. Tocar una la dibuja en el mapa.
 */
class JourneyFragment : Fragment() {

    private var _binding: FragmentJourneyBinding? = null
    private val binding get() = _binding!!
    private val viewModel: JourneyViewModel by viewModels()
    private val mainViewModel: MainViewModel by activityViewModels()

    private val adapter = JourneyAdapter { journey -> openOnMap(journey) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentJourneyBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        viewModel.init(
            from = args.getBundle(ARG_FROM)?.let { PlacePoint.fromBundle(it) }
                ?: PlacePoint.myLocation(getString(R.string.search_my_location)),
            to = args.getBundle(ARG_TO)?.let { PlacePoint.fromBundle(it) },
        )

        binding.back.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.from.setOnClickListener { pick(REQUEST_FROM, R.string.search_origin_hint) }
        binding.to.setOnClickListener { pick(REQUEST_TO, R.string.search_destination_hint) }
        binding.swap.setOnClickListener { viewModel.swap() }
        binding.`when`.setOnClickListener { pickTime() }
        binding.filters.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            viewModel.setFilter(
                when (checkedId) {
                    R.id.filter_bus -> JourneyFilter.BUS
                    R.id.filter_tram -> JourneyFilter.TRAM
                    R.id.filter_bizi -> JourneyFilter.BIZI
                    else -> JourneyFilter.ALL
                },
            )
        }
        binding.message.setOnClickListener { viewModel.retry() }
        binding.busNoticeClose.setOnClickListener { viewModel.dismissBusNotice() }
        binding.attribution.setOnClickListener { openUrl(TRANSITOUS_SOURCES_URL) }
        binding.results.layoutManager = LinearLayoutManager(requireContext())
        binding.results.adapter = adapter

        parentFragmentManager.setFragmentResultListener(REQUEST_FROM, viewLifecycleOwner) { _, result ->
            viewModel.setFrom(PlacePoint.fromBundle(result))
        }
        parentFragmentManager.setFragmentResultListener(REQUEST_TO, viewLifecycleOwner) { _, result ->
            viewModel.setTo(PlacePoint.fromBundle(result))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect { render(it) } }
                launch {
                    mainViewModel.state.collect { state ->
                        viewModel.onLocation(state.location)
                        adapter.bizi = biziByNumber(state.allStops)
                    }
                }
            }
        }
        if (mainViewModel.currentLocation == null) (activity as? MainActivity)?.requestLocation()
    }

    private fun render(state: JourneyState) {
        val binding = _binding ?: return
        binding.fromValue.text = state.from?.name.orEmpty()
        binding.fromIcon.setImageResource(if (state.from?.isMyLocation == true) R.drawable.ic_my_location else R.drawable.ic_place)
        binding.toValue.text = state.to?.name ?: getString(R.string.search_destination_hint)
        binding.toIcon.setImageResource(if (state.to?.isMyLocation == true) R.drawable.ic_my_location else R.drawable.ic_place)
        binding.`when`.text = state.departureMillis?.let {
            getString(R.string.journey_leave_at, DateFormat.getTimeFormat(requireContext()).format(it))
        } ?: getString(R.string.journey_leave_now)
        binding.progress.isInvisible = !state.loading
        val filterButton = when (state.filter) {
            JourneyFilter.ALL -> R.id.filter_all
            JourneyFilter.BUS -> R.id.filter_bus
            JourneyFilter.TRAM -> R.id.filter_tram
            JourneyFilter.BIZI -> R.id.filter_bizi
        }
        if (binding.filters.checkedButtonId != filterButton) binding.filters.check(filterButton)

        val shown = state.shown
        adapter.submitList(shown)
        val message = when {
            state.blocker == JourneyBlocker.NO_DESTINATION -> getString(R.string.journey_pick_destination)
            state.blocker == JourneyBlocker.NO_LOCATION -> getString(R.string.journey_no_location)
            state.blocker == JourneyBlocker.SAME_PLACE -> getString(R.string.journey_same_place)
            state.error != null -> Texts.error(requireContext(), state.error) + "\n" + getString(R.string.journey_tap_retry)
            state.loading && shown.isEmpty() -> getString(R.string.journey_loading)
            state.all != null && state.all.isEmpty() -> getString(R.string.journey_none)
            state.all != null && shown.isEmpty() -> getString(R.string.journey_none_filter)
            else -> null
        }
        binding.message.text = message
        binding.message.showAnimated(message != null)
        binding.resultsHeader.isVisible = shown.isNotEmpty()
        // La atribución sólo junto a las rutas, que es lo que viene de ahí.
        binding.attribution.isVisible = shown.isNotEmpty()
        // Avanza no publica horarios al día: las horas de bus sin tiempo real son estimaciones.
        val estimatedBus = !state.busNoticeDismissed && shown.any { journey -> journey.legs.any { it.estimated } }
        binding.busNotice.showAnimated(estimatedBus)
    }

    private fun pick(requestKey: String, hint: Int) {
        (activity as? MainActivity)?.openPlaceSearch(requestKey, getString(hint), allowMyLocation = true)
    }

    private fun pickTime() {
        val now = Calendar.getInstance()
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (DateFormat.is24HourFormat(requireContext())) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(now.get(Calendar.HOUR_OF_DAY))
            .setMinute(now.get(Calendar.MINUTE))
            .setNegativeButtonText(R.string.journey_leave_now)
            .build()
        picker.addOnPositiveButtonClickListener {
            val chosen = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, picker.hour)
                set(Calendar.MINUTE, picker.minute)
                set(Calendar.SECOND, 0)
                // Una hora que ya pasó hoy se entiende como mañana.
                if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            viewModel.setDeparture(chosen.timeInMillis)
        }
        picker.addOnNegativeButtonClickListener { viewModel.setDeparture(null) }
        picker.show(childFragmentManager, "time")
    }

    private fun openOnMap(journey: Journey) {
        mainViewModel.showJourney(journey, viewModel.state.value.to?.name.orEmpty())
        (activity as? MainActivity)?.showMapOverlaysClosed()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class JourneyAdapter(private val onClick: (Journey) -> Unit) :
        ListAdapter<Journey, JourneyAdapter.Holder>(Diff) {

        var bizi: Map<String, BiziStation> = emptyMap()

        class Holder(val binding: ItemJourneyBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemJourneyBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val journey = getItem(position)
            val context = holder.itemView.context
            with(holder.binding) {
                times.text = JourneyViews.times(context, journey)
                duration.text = JourneyViews.duration(context, journey.durationMillis)
                JourneyViews.fillChips(legs, journey)
                val summary = JourneyViews.summary(context, journey, bizi)
                detail.text = summary
                detail.isVisible = summary.isNotEmpty()
                root.setOnClickListener { onClick(journey) }
            }
        }

        private object Diff : DiffUtil.ItemCallback<Journey>() {
            override fun areItemsTheSame(oldItem: Journey, newItem: Journey) = oldItem == newItem
            override fun areContentsTheSame(oldItem: Journey, newItem: Journey) = oldItem == newItem
        }
    }

    companion object {
        private const val ARG_FROM = "from"
        private const val ARG_TO = "to"
        private const val REQUEST_FROM = "journey_from"
        private const val REQUEST_TO = "journey_to"

        fun newInstance(from: PlacePoint?, to: PlacePoint?) = JourneyFragment().apply {
            arguments = Bundle().apply {
                putBundle(ARG_FROM, from?.toBundle())
                putBundle(ARG_TO, to?.toBundle())
            }
        }
    }
}
