package es.zazamoving.ui.stops

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import es.zazamoving.R
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.databinding.FragmentStopsBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.StopItem
import es.zazamoving.ui.StopsUiState
import es.zazamoving.ui.common.ModeToggles
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.showAnimated
import es.zazamoving.ui.detail.StopSheetFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * "Cerca": búsqueda por nombre, número o línea; sin texto, las más cercanas.
 *
 * Se cargan [PAGE] filas y, al llegar abajo, otras tantas, hasta el final.
 * La lista se prepara fuera del hilo principal, y la posición sólo la
 * reordena si te has movido de verdad (el GPS manda una cada pocos segundos).
 */
class StopListFragment : Fragment() {

    private var _binding: FragmentStopsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()
    private var pulled = false

    /** Cuántas filas se piden ahora; vuelve a [PAGE] al cambiar la búsqueda o los modos. */
    private val limit = MutableStateFlow(PAGE)
    private var hasMore = false

    private data class Page(val state: StopsUiState, val items: List<StopItem>, val total: Int)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentStopsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = StopAdapter(
            onClick = { StopSheetFragment.show(childFragmentManager, it.stop.key) },
            onFavourite = { viewModel.toggleFavourite(it.stop.key) },
        )
        val layout = LinearLayoutManager(requireContext())
        binding.list.layoutManager = layout
        binding.list.adapter = adapter
        binding.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                // Cerca del final, la siguiente tanda (antes de llegar, para no ver el corte).
                if (dy > 0 && hasMore && layout.findLastVisibleItemPosition() >= adapter.itemCount - PRELOAD) {
                    hasMore = false
                    limit.value += PAGE
                }
            }
        })
        binding.search.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
        // La rueda sólo con un tirón del usuario: el refresco automático de cada minuto no la enseña.
        binding.swipe.setOnRefreshListener {
            pulled = true
            viewModel.refresh(force = true)
        }
        val chips = ModeToggles(binding.modeToggles) { mode, visible -> viewModel.setModeVisible(mode, visible) }

        // La posición, aparte y asentada; el resto del estado, sin ella (si no,
        // cada lectura del GPS volvería a preparar la lista aunque no te muevas).
        val settled = viewModel.state.map { it.location }.settled(RESORT_METERS)
        val rest = viewModel.state.map { it.copy(location = null) }.distinctUntilChanged()
        val pages = combine(rest, settled, limit) { state, from, size ->
            val (items, total) = state.listItems(size, from)
            Page(state.copy(location = from), items, total)
        }.flowOn(Dispatchers.Default)

        // Nueva búsqueda o modos distintos: otra vez desde arriba y con la primera tanda.
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.state.map { it.query to it.visibleModes }.distinctUntilChanged().drop(1).collect {
                limit.value = PAGE
                binding.list.scrollToPosition(0)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                pages.collect { (state, items, total) ->
                    chips.render(state.visibleModes)
                    hasMore = items.size < total
                    adapter.submitList(items)
                    if (!state.refreshing) pulled = false
                    binding.swipe.isRefreshing = pulled && state.refreshing
                    binding.empty.showAnimated(items.isEmpty() && !state.refreshing)
                    binding.empty.text = when {
                        state.allStops.isEmpty() && state.lastError != null -> Texts.error(requireContext(), state.lastError)
                        state.query.isNotBlank() -> getString(R.string.search_no_results)
                        else -> getString(R.string.list_empty)
                    }
                    binding.header.text = if (state.query.isBlank() && state.location != null) {
                        getString(R.string.list_header_nearby)
                    } else if (state.query.isBlank()) {
                        getString(R.string.list_header_no_location)
                    } else {
                        resources.getQuantityString(R.plurals.list_header_results, total, total)
                    }
                }
            }
        }
    }

    /** Sólo deja pasar una posición nueva si está a más de [meters] de la última que dejó pasar. */
    private fun Flow<Coordinates?>.settled(meters: Double): Flow<Coordinates?> = flow {
        var last: Coordinates? = null
        var first = true
        collect { position ->
            val previous = last
            val moved = when {
                position == null || previous == null -> position != previous
                else -> previous.distanceTo(position) > meters
            }
            if (first || moved) {
                first = false
                last = position
                emit(position)
            }
        }
    }.distinctUntilChanged()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        /** Filas por tanda: llenan la pantalla de sobra y se preparan al instante. */
        const val PAGE = 30

        /** A cuántas filas del final se pide la siguiente tanda. */
        const val PRELOAD = 8

        /** Hay que moverse esto para que la lista se reordene por cercanía. */
        const val RESORT_METERS = 25.0
    }
}
