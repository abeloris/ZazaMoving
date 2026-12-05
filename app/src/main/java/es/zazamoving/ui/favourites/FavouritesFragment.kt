package es.zazamoving.ui.favourites

import android.os.Bundle
import android.net.Uri
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.search.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import es.zazamoving.R
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.databinding.FragmentFavouritesBinding
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.detail.StopSheetFragment
import es.zazamoving.ui.places.PlaceDialogs
import es.zazamoving.ui.places.PlacePoint
import es.zazamoving.ui.places.PlaceImporter
import es.zazamoving.ui.stops.StopAdapter
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Todo lo guardado, en dos secciones bien separadas: las ubicaciones (casa,
 * trabajo…) y las paradas y estaciones marcadas con la estrella, ordenadas por
 * cercanía y con su estado en directo.
 */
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

    /** Lo buscado en Favoritos (ubicaciones y paradas). */
    private val query = MutableStateFlow("")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFavouritesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val placesEmpty = MessageAdapter(getString(R.string.places_empty))
        val noResults = MessageAdapter(getString(R.string.places_no_results))
        val search = SearchFieldAdapter { query.value = it }
        val places = PlacesAdapter(
            onOpen = { (activity as? MainActivity)?.showPlaceOnMap(it) },
            onEdit = ::edit,
            onDelete = ::delete,
            onFolderMenu = ::folderMenu,
            onNewFolder = {
                PlaceDialogs.askText(requireContext(), R.string.folder_new, "", R.string.folder_name_hint) { viewModel.addFolder(it) }
            },
            onPlacesMoved = { viewModel.reorderPlaces(it) },
            onFoldersMoved = { viewModel.orderFolders(it) },
        )
        val stopsEmpty = MessageAdapter(getString(R.string.favourites_empty))
        val stops = StopAdapter(
            onClick = { StopSheetFragment.show(childFragmentManager, it.stop.key) },
            onFavourite = { viewModel.toggleFavourite(it.stop.key) },
        )
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = ConcatAdapter(
            ScreenTitleAdapter(getString(R.string.nav_favourites)),
            search,
            SectionHeaderAdapter(
                getString(R.string.saved_places),
                getString(R.string.place_add_short),
                secondaryIcon = R.drawable.ic_more_vert,
                secondaryLabel = getString(R.string.places_more),
                onSecondary = ::placesMenu,
            ) { addPlace() },
            placesEmpty,
            noResults,
            places,
            SectionHeaderAdapter(getString(R.string.favourites_section_stops)),
            stopsEmpty,
            stops,
        )
        places.attachDrag(binding.list)
        // La rueda sólo con un tirón del usuario: el refresco automático de cada minuto no la enseña.
        binding.swipe.setOnRefreshListener {
            pulled = true
            viewModel.refresh(force = true)
        }

        parentFragmentManager.setFragmentResultListener(REQUEST_ADD_PLACE, viewLifecycleOwner) { _, result ->
            addFromSearch(PlacePoint.fromBundle(result))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(viewModel.state, query) { state, text -> state to text }.collect { (state, text) ->
                        val all = state.favouriteItems()
                        val terms = TextNormalizer.normalize(text).split(' ').filter { it.isNotEmpty() }
                        val items = if (terms.isEmpty()) all else all.filter { item ->
                            val name = TextNormalizer.normalize(item.stop.name)
                            terms.all { it in name }
                        }
                        stops.submitList(items)
                        stopsEmpty.visible = all.isEmpty()
                        if (!state.refreshing) pulled = false
                        binding.swipe.isRefreshing = pulled && state.refreshing
                    }
                }
                launch {
                    // Sueltos primero, luego cada carpeta con su título (también las vacías, para poder arrastrar a ellas).
                    combine(viewModel.savedPlaces, viewModel.folders, query) { saved, folders, text -> Triple(saved, folders, text) }
                        .collect { (saved, folders, text) ->
                            // Con bastantes ubicaciones, buscador arriba.
                            search.visible = saved.size >= PlaceList.SEARCH_FROM
                            places.submit(saved, folders)
                            places.query = text
                            placesEmpty.visible = saved.isEmpty() && folders.isEmpty()
                            noResults.visible = places.isEmptySearch
                        }
                }
            }
        }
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

    private fun delete(place: SavedPlace) {
        viewModel.removePlace(place.id)
        Snackbar.make(binding.root, getString(R.string.place_deleted, place.name), Snackbar.LENGTH_LONG)
            .setAction(R.string.undo) { viewModel.restorePlace(place) }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val REQUEST_ADD_PLACE = "favourites_add_place"
        const val KMZ_MIME = "application/vnd.google-earth.kmz"
    }
}
