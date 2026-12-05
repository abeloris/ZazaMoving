package es.zazamoving.ui.places

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.PlaceResult
import es.zazamoving.core.search.StopSearch
import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.core.share.SharedLocation
import es.zazamoving.core.share.SharedLocationParser
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.databinding.FragmentPlaceSearchBinding
import es.zazamoving.databinding.ItemSearchHitBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.hideKeyboard
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Buscador de sitios a pantalla completa. Primero lo local (ubicaciones
 * guardadas y paradas, al instante); debajo, las direcciones de Photon.
 * Mientras llega una respuesta nueva se siguen viendo las de la anterior que
 * aún encajan con lo escrito. Devuelve el [PlacePoint] elegido con setFragmentResult.
 */
class PlaceSearchFragment : Fragment() {

    private var _binding: FragmentPlaceSearchBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    private val requestKey by lazy { requireArguments().getString(ARG_REQUEST).orEmpty() }
    private val allowMyLocation by lazy { requireArguments().getBoolean(ARG_MY_LOCATION) }

    private val adapter = HitAdapter { choose(it.point) }
    private var remoteJob: Job? = null
    private var localJob: Job? = null
    private var localHits: List<Hit> = emptyList()
    /** Últimos resultados de Photon, con su texto normalizado para filtrarlos sin red. */
    private var remoteHits: List<Pair<Hit, String>> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPlaceSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.search.hint = requireArguments().getString(ARG_HINT)
        binding.back.setOnClickListener { close() }
        binding.results.layoutManager = LinearLayoutManager(requireContext())
        binding.results.adapter = adapter

        binding.search.doAfterTextChanged { onQueryChanged(it?.toString().orEmpty()) }
        binding.search.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchRemote(binding.search.text?.toString().orEmpty(), immediately = true)
                true
            } else {
                false
            }
        }
        onQueryChanged("")
        viewLifecycleOwner.lifecycleScope.launch { requireContext().appContainer.journeys.warmUpPlaces() }
        binding.search.requestFocus()
        binding.search.post {
            WindowCompat.getInsetsController(requireActivity().window, binding.search).show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun onQueryChanged(text: String) {
        if (showPasted(text)) return
        searchLocal(text)
        searchRemote(text, immediately = false)
    }

    /**
     * Algo pegado de otra app: `geo:41.65,-0.88?q=…` (lo que copia Google
     * Maps), un enlace de mapas o coordenadas. Sale como único resultado, sin
     * buscarlo en Photon. Los enlaces cortos se resuelven en un momento.
     */
    private fun showPasted(text: String): Boolean {
        val shared = SharedLocationParser.parse(text)
        if (shared == null || shared is SharedLocation.Query) return false
        remoteJob?.cancel()
        localJob?.cancel()
        remoteHits = emptyList()
        val label = getString(R.string.shared_place)
        fun show(point: PlacePoint?) {
            localHits = listOfNotNull(point?.let { Hit(it, R.drawable.ic_place, null) })
            renderHits("")
            if (point == null) showStatus(getString(R.string.shared_not_found))
        }
        when (shared) {
            is SharedLocation.Point -> show(PlacePoint(shared.name.ifEmpty { label }, coordinatesText(shared.position), shared.position))
            is SharedLocation.NeedsRedirect -> remoteJob = viewLifecycleOwner.lifecycleScope.launch {
                _binding?.progress?.isInvisible = false
                val near = viewModel.currentLocation ?: Coordinates.ZARAGOZA_CENTRE
                val point = requireContext().appContainer.sharedLocations.resolve(text, near, label)
                _binding?.progress?.isInvisible = true
                show(point?.let { it.copy(detail = it.detail.ifEmpty { it.position?.let(::coordinatesText).orEmpty() }) })
            }
            is SharedLocation.Query -> Unit
        }
        return true
    }

    private fun coordinatesText(position: Coordinates) =
        String.format(Locale.ROOT, "%.5f, %.5f", position.latitude, position.longitude)

    /** Ubicaciones guardadas y paradas, fuera del hilo principal: cada letra cancela la búsqueda anterior. */
    private fun searchLocal(text: String) {
        localJob?.cancel()
        val context = requireContext()
        val myLocationLabel = getString(R.string.search_my_location)
        val savedLabel = getString(R.string.search_saved)
        val savedTint = MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorPrimary)
        val saved = viewModel.savedPlaces.value
        val state = viewModel.state.value
        localJob = viewLifecycleOwner.lifecycleScope.launch {
            val hits = withContext(Dispatchers.Default) {
                val query = TextNormalizer.normalize(text)
                buildList {
                    if (allowMyLocation && (query.isEmpty() || TextNormalizer.normalize(myLocationLabel).contains(query))) {
                        add(Hit(PlacePoint.myLocation(myLocationLabel), R.drawable.ic_my_location, null))
                    }
                    saved.filter { query.isEmpty() || TextNormalizer.normalize(it.name).contains(query) }
                        .forEach { add(Hit(PlacePoint(it.name, savedLabel, it.position), PlaceIcon.of(it.icon).drawable, savedTint)) }
                    if (query.length >= 2) {
                        StopSearch.search(state.allStops, text, TransportMode.entries.toSet(), state.location, limit = 6).forEach { ranked ->
                            val stop = ranked.stop
                            add(
                                Hit(
                                    PlacePoint(stop.name, Texts.summary(context, stop), stop.position),
                                    ModeStyle.icon(stop.mode),
                                    ContextCompat.getColor(context, ModeStyle.color(stop.mode)),
                                ),
                            )
                        }
                    }
                }
            }
            localHits = hits
            renderHits(text)
        }
    }

    /** Lo local primero y, debajo, lo de Photon que encaja con lo escrito ahora mismo. */
    private fun renderHits(text: String) {
        val binding = _binding ?: return
        val terms = TextNormalizer.normalize(text).split(' ').filter { it.isNotEmpty() }
        val remote = if (terms.isEmpty()) emptyList() else remoteHits.filter { (_, haystack) -> terms.all { haystack.contains(it) } }.map { it.first }
        adapter.submitList(localHits + remote)
        binding.status.isVisible = false
    }

    /** Espera a una pausa al escribir y pregunta a Photon. */
    private fun searchRemote(text: String, immediately: Boolean) {
        remoteJob?.cancel()
        val query = text.trim()
        if (query.length < MIN_REMOTE_CHARS) {
            remoteHits = emptyList()
            _binding?.progress?.isInvisible = true
            return
        }
        val source = requireContext().appContainer.journeys
        // Ya buscado antes: al instante y sin esperar a que se deje de escribir.
        source.cachedPlaces(query)?.let { cached ->
            showRemote(cached, query)
            return
        }
        remoteJob = viewLifecycleOwner.lifecycleScope.launch {
            if (!immediately) delay(DEBOUNCE_MILLIS)
            binding.progress.isInvisible = false
            val near = viewModel.currentLocation ?: Coordinates.ZARAGOZA_CENTRE
            val outcome = source.searchPlaces(query, near)
            // Al pulsar "Buscar", además Nominatim (sólo entonces: sus normas no dejan buscar mientras se escribe).
            val more = if (immediately) source.searchMore(query) else emptyList()
            binding.progress.isInvisible = true
            when (outcome) {
                is Outcome.Success -> showRemote(merge(outcome.value, more), query)
                is Outcome.Failure -> if (more.isNotEmpty()) showRemote(more, query) else showStatus(Texts.error(requireContext(), outcome.error))
            }
        }
    }

    /** Photon primero; de Nominatim, sólo lo que no esté ya (mismo elemento de OSM o a menos de 40 m con el mismo nombre). */
    private fun merge(photon: List<PlaceResult>, nominatim: List<PlaceResult>): List<PlaceResult> =
        photon + nominatim.filter { extra ->
            photon.none { it.osmRef != null && it.osmRef == extra.osmRef } &&
                photon.none { it.name.equals(extra.name, ignoreCase = true) && it.position.distanceTo(extra.position) < 40 }
        }

    private fun showRemote(results: List<PlaceResult>, query: String) {
        remoteHits = results.map { it.toHit() to TextNormalizer.normalize("${it.name} ${it.detail}") }
        renderHits(binding.search.text?.toString().orEmpty())
        if (results.isEmpty() && query.isNotEmpty()) showStatus(getString(R.string.search_nothing))
    }

    private fun PlaceResult.toHit() = Hit(PlacePoint(name, detail, position, osmRef = osmRef), R.drawable.ic_place, null)

    private fun showStatus(text: String) {
        val binding = _binding ?: return
        binding.status.text = text
        binding.status.isVisible = true
    }

    private fun choose(point: PlacePoint) {
        parentFragmentManager.setFragmentResult(requestKey, point.toBundle())
        close()
    }

    private fun close() {
        binding.search.hideKeyboard()
        parentFragmentManager.popBackStack()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class Hit(val point: PlacePoint, @DrawableRes val icon: Int, val tint: Int?)

    private class HitAdapter(private val onClick: (Hit) -> Unit) : ListAdapter<Hit, HitAdapter.Holder>(Diff) {
        class Holder(val binding: ItemSearchHitBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemSearchHitBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val hit = getItem(position)
            with(holder.binding) {
                icon.setImageResource(hit.icon)
                icon.imageTintList = ColorStateList.valueOf(
                    hit.tint ?: MaterialColors.getColor(icon, com.google.android.material.R.attr.colorOnSurfaceVariant),
                )
                title.text = hit.point.name
                detail.text = hit.point.detail
                detail.isVisible = hit.point.detail.isNotEmpty()
                root.setOnClickListener { onClick(hit) }
            }
        }

        private object Diff : DiffUtil.ItemCallback<Hit>() {
            override fun areItemsTheSame(oldItem: Hit, newItem: Hit) = oldItem.point == newItem.point
            override fun areContentsTheSame(oldItem: Hit, newItem: Hit) = oldItem == newItem
        }
    }

    companion object {
        private const val ARG_REQUEST = "request"
        private const val ARG_HINT = "hint"
        private const val ARG_MY_LOCATION = "my_location"
        /** Photon es un autocompletado: basta con esperar a la pausa entre dos letras. */
        private const val DEBOUNCE_MILLIS = 200L
        private const val MIN_REMOTE_CHARS = 3

        fun newInstance(requestKey: String, hint: String, allowMyLocation: Boolean) = PlaceSearchFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST, requestKey)
                putString(ARG_HINT, hint)
                putBoolean(ARG_MY_LOCATION, allowMyLocation)
            }
        }
    }
}
