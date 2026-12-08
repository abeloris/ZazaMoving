package es.zazamoving.ui.favourites

import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import es.zazamoving.R
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.databinding.FragmentFavouritesBinding
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.StopItem
import es.zazamoving.ui.StopsUiState
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.detail.StopSheetFragment
import es.zazamoving.ui.places.PlaceDialogs
import es.zazamoving.ui.places.PlaceImporter
import es.zazamoving.ui.places.PlacePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Favoritos: "Tus paradas" como panel de llegadas (por cercanía o en tu orden) y
 * las ubicaciones guardadas. Todo se ordena arrastrando.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavouritesFragment : Fragment() {

    private var _binding: FragmentFavouritesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()
    private var pulled = false

    /** Importar ubicaciones de un fichero (GPX, KML o KMZ, p. ej. exportado de CoMaps). */
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) (activity as? MainActivity)?.importPlaces(uri)
    }

    /** Carpeta que se está exportando (null = todas), mientras se elige dónde guardar. */
    private var exporting: String? = null

    /** Exportar a KMZ: copia de seguridad, o para llevarlas a CoMaps u Organic Maps. */
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument(KMZ_MIME)) { uri ->
        if (uri != null) export(uri, exporting)
    }

    /** Lo buscado en cada pestaña. */
    private val stopQuery = MutableStateFlow("")
    private val placeQuery = MutableStateFlow("")

    /** Pestaña a la vista: paradas (por defecto) o ubicaciones. */
    private val tab = MutableStateFlow(Tab.STOPS)

    private enum class Tab { STOPS, PLACES }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFavouritesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val placesEmpty = MessageAdapter(getString(R.string.places_empty), R.drawable.ic_bookmark)
        val noResults = MessageAdapter(getString(R.string.places_no_results), R.drawable.ic_search)
        val placeSearch = SearchFieldAdapter { placeQuery.value = it }
        val stopSearch = SearchFieldAdapter { stopQuery.value = it }
        val places = PlacesAdapter(
            onOpen = { (activity as? MainActivity)?.showPlaceOnMap(it) },
            onDirections = { place ->
                (activity as? MainActivity)?.openJourney(to = PlacePoint(place.name, place.address, place.position, savedId = place.id))
            },
            onEdit = ::edit,
            onDelete = ::delete,
            onFolderMenu = ::folderMenu,
            onNewFolder = {
                PlaceDialogs.askText(requireContext(), R.string.folder_new, "", R.string.folder_name_hint) { viewModel.addFolder(it) }
            },
            onPlacesMoved = { viewModel.reorderPlaces(it) },
            onFoldersMoved = { viewModel.orderFolders(it) },
        )
        val stopsEmpty = MessageAdapter(getString(R.string.favourites_empty), R.drawable.ic_star_border)
        val stops = FavouriteStopsAdapter(
            onOpen = { StopSheetFragment.show(childFragmentManager, it.stop.key) },
            onMore = ::stopMenu,
            onReordered = { keys ->
                val wasNearby = viewModel.favouritesNearbyFirst.value
                viewModel.reorderFavourites(keys)
                if (wasNearby) _binding?.let { Snackbar.make(it.root, R.string.favourite_sorted_mine, Snackbar.LENGTH_SHORT).show() }
            },
        )
        // Orden de las paradas: por cercanía o el tuyo (al arrastrar una, pasa a ser el tuyo).
        val stopsHeader = SectionHeaderAdapter(
            getString(R.string.favourites_section_stops),
            actionIcon = R.drawable.ic_sort,
        ) { viewModel.setFavouritesNearbyFirst(!viewModel.favouritesNearbyFirst.value) }
        val placesHeader = SectionHeaderAdapter(
            getString(R.string.saved_places),
            getString(R.string.place_add_short),
            secondaryIcon = R.drawable.ic_more_vert,
            secondaryLabel = getString(R.string.places_more),
            onSecondary = ::placesMenu,
        ) { addPlace() }
        val pages = mapOf(
            Tab.STOPS to ConcatAdapter(stopSearch, stopsHeader, stopsEmpty, stops),
            Tab.PLACES to ConcatAdapter(placeSearch, placesHeader, placesEmpty, noResults, places),
        )
        val layout = LinearLayoutManager(requireContext())
        binding.list.layoutManager = layout
        stops.attachDrag(binding.list)
        places.attachDrag(binding.list)

        // Cada pestaña recuerda hasta dónde se había bajado.
        val scroll = mutableMapOf<Tab, Parcelable?>()
        savedInstanceState?.getString(STATE_TAB)?.let { saved -> Tab.entries.firstOrNull { it.name == saved } }?.let { tab.value = it }
        binding.tabs.check(if (tab.value == Tab.STOPS) R.id.tab_stops else R.id.tab_places)
        fun showPage(next: Tab) {
            if (binding.list.adapter != null) scroll[tab.value] = layout.onSaveInstanceState()
            tab.value = next
            binding.list.adapter = pages.getValue(next)
            scroll[next]?.let(layout::onRestoreInstanceState)
            // Tirar para actualizar sólo tiene sentido con los tiempos de las paradas.
            binding.swipe.isEnabled = next == Tab.STOPS
        }
        showPage(tab.value)
        binding.tabs.addOnButtonCheckedListener { _, id, checked ->
            if (checked) showPage(if (id == R.id.tab_places) Tab.PLACES else Tab.STOPS)
        }
        // La rueda sólo con un tirón del usuario: el refresco automático de cada minuto no la enseña.
        binding.swipe.setOnRefreshListener {
            pulled = true
            viewModel.refresh(force = true)
            viewLifecycleOwner.lifecycleScope.launch { board.refresh(favouriteBusStops(viewModel.state.value), force = true) }
        }

        parentFragmentManager.setFragmentResultListener(REQUEST_ADD_PLACE, viewLifecycleOwner) { _, result ->
            addFromSearch(PlacePoint.fromBundle(result))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // Fuera del hilo principal y sólo con la pestaña a la vista: el
                    // estado cambia con cada lectura del GPS y buscar las favoritas
                    // recorre todas las paradas.
                    stopsShown().flatMapLatest { visible ->
                        if (!visible) {
                            emptyFlow()
                        } else {
                            combine(viewModel.state, stopQuery, viewModel.favouritesOrder, viewModel.favouritesNearbyFirst, board.live) {
                                state, text, order, nearby, live -> favourites(state, text, order, nearby, live)
                            }
                        }
                    }.distinctUntilChanged().flowOn(Dispatchers.Default).collect { list ->
                        stops.submit(list.cards)
                        stopsEmpty.visible = list.total == 0
                        stopSearch.visible = list.total >= PlaceList.SEARCH_FROM
                        stopsHeader.title = if (list.total == 0) {
                            getString(R.string.favourites_section_stops)
                        } else {
                            resources.getQuantityString(R.plurals.favourite_stops_count, list.total, list.total)
                        }
                        stopCount = list.cards.size
                        renderSort(stopsHeader)
                        if (!list.refreshing) pulled = false
                        _binding?.swipe?.isRefreshing = pulled && list.refreshing
                    }
                }
                launch { viewModel.favouritesNearbyFirst.collect { renderSort(stopsHeader) } }
                launch {
                    // Tiempos de los buses favoritos cada 30 s, sólo con la pestaña a la vista;
                    // si cambian las favoritas, enseguida.
                    stopsShown().flatMapLatest { visible ->
                        if (visible) viewModel.state.map { favouriteBusStops(it) } else flowOf(emptyList())
                    }.distinctUntilChanged().flowOn(Dispatchers.Default).collectLatest { buses ->
                        while (buses.isNotEmpty()) {
                            board.refresh(buses)
                            delay(BOARD_REFRESH_MILLIS)
                        }
                    }
                }
                launch {
                    // Sueltos primero, luego cada carpeta con su título (también las vacías, para poder arrastrar a ellas).
                    combine(viewModel.savedPlaces, viewModel.folders, placeQuery) { saved, folders, text -> Triple(saved, folders, text) }
                        .collect { (saved, folders, text) ->
                            // Con bastantes ubicaciones, buscador arriba.
                            placeSearch.visible = saved.size >= PlaceList.SEARCH_FROM
                            placesHeader.title = if (saved.isEmpty()) {
                                getString(R.string.saved_places)
                            } else {
                                resources.getQuantityString(R.plurals.places_count, saved.size, saved.size)
                            }
                            places.submit(saved, folders)
                            places.query = text
                            placesEmpty.visible = saved.isEmpty() && folders.isEmpty()
                            noResults.visible = places.isEmptySearch
                        }
                }
            }
        }
    }

    private val board: FavouritesBoardViewModel by viewModels()

    /** Paradas a la vista en "Tus paradas": con menos de dos, ordenar no pinta nada. */
    private var stopCount = 0

    /** Botón de orden de "Tus paradas": "Cercanía" o "Tu orden"; tocarlo cambia. */
    private fun renderSort(header: SectionHeaderAdapter) {
        val order = getString(if (viewModel.favouritesNearbyFirst.value) R.string.favourite_sort_nearby else R.string.favourite_sort_mine)
        header.actionDescription = getString(R.string.favourite_sort_description, order)
        header.action = order.takeIf { stopCount >= 2 }
    }

    /** Postes de bus favoritos con tiempos en directo (los rurales no los tienen), como mucho [MAX_BOARD]. */
    private fun favouriteBusStops(state: StopsUiState): List<BusStop> =
        state.allStops.asSequence()
            .filter { it.key in state.favourites }
            .filterIsInstance<BusStop>()
            .filter { !it.isRural }
            .take(MAX_BOARD)
            .toList()

    private data class FavouriteList(val cards: List<FavouriteCard>, val total: Int, val refreshing: Boolean)

    /** Las paradas sólo se calculan y actualizan con su pestaña a la vista. */
    private fun stopsShown() = combine(shown, tab) { visible, current -> visible && current == Tab.STOPS }.distinctUntilChanged()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.value.name)
    }

    private fun favourites(
        state: StopsUiState,
        text: String,
        order: List<String>,
        nearbyFirst: Boolean,
        live: Map<StopKey, FavouritesBoardViewModel.Live>,
    ): FavouriteList {
        val byDistance = state.favouriteItems()
        // En tu orden: las que no tienen sitio (recién añadidas) al final, por cercanía.
        val all = if (nearbyFirst) {
            byDistance
        } else {
            val index = order.withIndex().associate { (i, key) -> key to i }
            byDistance.sortedBy { index[it.stop.key.encode()] ?: Int.MAX_VALUE }
        }
        val terms = TextNormalizer.normalize(text).split(' ').filter { it.isNotEmpty() }
        val items = if (terms.isEmpty()) all else all.filter { item ->
            val name = TextNormalizer.normalize(item.stop.name)
            terms.all { it in name }
        }
        return FavouriteList(items.map { FavouriteCard(it, live[it.stop.key]) }, all.size, state.refreshing)
    }

    /** Opciones de una parada favorita: verla en el mapa, ir hasta ella o quitarla. */
    private fun stopMenu(item: StopItem, anchor: View) {
        PopupMenu(requireContext(), anchor, Gravity.END).apply {
            menu.add(0, 1, 0, R.string.show_on_map)
            menu.add(0, 2, 1, R.string.directions)
            menu.add(0, 3, 2, R.string.favourite_remove)
            setOnMenuItemClickListener { option ->
                val stop = item.stop
                when (option.itemId) {
                    1 -> (activity as? MainActivity)?.showOnMap(stop.key.encode())
                    2 -> (activity as? MainActivity)?.openJourney(to = PlacePoint(stop.name, Texts.summary(requireContext(), stop), stop.position))
                    3 -> confirmUnfavourite(item)
                }
                true
            }
        }.show()
    }

    private val shown = MutableStateFlow(!isHidden)

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        shown.value = !hidden
    }

    private fun addPlace() {
        (activity as? MainActivity)?.openPlaceSearch(REQUEST_ADD_PLACE, getString(R.string.search_place_hint), allowMyLocation = true)
    }

    private fun addFromSearch(point: PlacePoint) {
        val position = point.position ?: viewModel.currentLocation ?: return
        val name = if (point.isMyLocation) "" else point.name
        PlaceDialogs.saveNew(requireContext(), viewModel, position, name, PlacePoint.addressOf(point, getString(R.string.map_point))) { saved ->
            _binding?.let { Snackbar.make(it.root, getString(R.string.place_saved, saved), Snackbar.LENGTH_SHORT).show() }
        }
    }

    private fun edit(place: SavedPlace) {
        PlaceDialogs.askPlace(
            requireContext(), R.string.place_rename_title, place.name, place.icon, place.name, place.address, place.folder, viewModel.folders.value,
        ) { name, icon, folder -> viewModel.updatePlace(place.id, name, icon, folder) }
    }

    /** Importar o exportar las ubicaciones guardadas. */
    private fun placesMenu(anchor: View) {
        PopupMenu(requireContext(), anchor, Gravity.END).apply {
            menuInflater.inflate(R.menu.places_actions, menu)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.places_import -> pickFile.launch(PlaceImporter.MIME_TYPES)
                    R.id.places_export -> startExport(null)
                }
                true
            }
        }.show()
    }

    /** Pide dónde guardar el KMZ de [folder] (null = todas). */
    private fun startExport(folder: String?) {
        val any = viewModel.savedPlaces.value.any { folder == null || it.folder == folder }
        if (!any) {
            Snackbar.make(binding.root, R.string.export_nothing, Snackbar.LENGTH_SHORT).show()
            return
        }
        exporting = folder
        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
        saveFile.launch(getString(R.string.export_file_name, folder ?: date) + ".kmz")
    }

    private fun export(uri: Uri, folder: String?) {
        val bytes = viewModel.exportPlaces(folder)
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false)
            }
            _binding?.let { Snackbar.make(it.root, if (ok) R.string.export_done else R.string.export_failed, Snackbar.LENGTH_SHORT).show() }
        }
    }

    /** Opciones de una carpeta: icono, nombre, exportarla o borrarla. */
    private fun folderMenu(folder: PlaceRow.Folder, anchor: View) {
        PopupMenu(requireContext(), anchor, Gravity.END).apply {
            menuInflater.inflate(R.menu.folder_actions, menu)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.folder_icon -> PlaceDialogs.askIcon(
                        requireContext(), getString(R.string.folder_icon_title, folder.name), folder.icon,
                    ) { viewModel.setFolderIcon(folder.name, it) }
                    R.id.folder_rename -> PlaceDialogs.askText(requireContext(), R.string.folder_action_rename, folder.name, R.string.folder_name_hint) {
                        viewModel.renameFolder(folder.name, it)
                    }
                    R.id.folder_export -> startExport(folder.name)
                    R.id.folder_delete -> deleteFolder(folder)
                }
                true
            }
        }.show()
    }

    /** Una carpeta vacía se borra sin más; con sitios, se elige si se borran también (y se puede deshacer). */
    private fun deleteFolder(folder: PlaceRow.Folder) {
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.folder_delete_title, folder.name))
        if (folder.count == 0) {
            dialog.setPositiveButton(R.string.folder_action_delete) { _, _ -> viewModel.deleteFolder(folder.name) }
                .setNegativeButton(R.string.cancel, null)
        } else {
            dialog.setMessage(resources.getQuantityString(R.plurals.folder_delete_choice, folder.count, folder.count))
                .setPositiveButton(R.string.folder_delete_with_places) { _, _ ->
                    val undo = viewModel.deleteFolderWithPlaces(folder.name)
                    _binding?.let {
                        Snackbar.make(it.root, getString(R.string.folder_deleted, folder.name), Snackbar.LENGTH_LONG)
                            .setAction(R.string.undo) { undo() }
                            .show()
                    }
                }
                .setNegativeButton(R.string.folder_delete_only) { _, _ -> viewModel.deleteFolder(folder.name) }
                .setNeutralButton(R.string.cancel, null)
        }
        dialog.show()
    }

    /** Borrar pregunta antes (y aún se puede deshacer). */
    private fun delete(place: SavedPlace) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.place_delete_title, place.name))
            .setPositiveButton(R.string.place_delete) { _, _ ->
                viewModel.removePlace(place.id)
                _binding?.let {
                    Snackbar.make(it.root, getString(R.string.place_deleted, place.name), Snackbar.LENGTH_LONG)
                        .setAction(R.string.undo) { viewModel.restorePlace(place) }
                        .show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Aquí, quitar la estrella hace desaparecer la parada: se pregunta antes. */
    private fun confirmUnfavourite(item: StopItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.favourite_remove_title, item.stop.name))
            .setPositiveButton(R.string.favourite_remove_action) { _, _ -> viewModel.toggleFavourite(item.stop.key) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val REQUEST_ADD_PLACE = "favourites_add_place"
        const val KMZ_MIME = "application/vnd.google-earth.kmz"

        /** Cada cuánto se piden los tiempos de los buses favoritos con la pestaña a la vista. */
        const val BOARD_REFRESH_MILLIS = 30_000L

        private const val STATE_TAB = "favourites_tab"

        /** Como mucho, tantos postes a la vez (cada uno es una petición). */
        const val MAX_BOARD = 12
    }
}
