package es.zazamoving.ui.favourites

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFavouritesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val placesEmpty = MessageAdapter(getString(R.string.places_empty))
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
            SectionHeaderAdapter(getString(R.string.saved_places), getString(R.string.place_add_short)) { addPlace() },
            placesEmpty,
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
                    viewModel.state.collect { state ->
                        val items = state.favouriteItems()
                        stops.submitList(items)
                        stopsEmpty.visible = items.isEmpty()
                        if (!state.refreshing) pulled = false
                        binding.swipe.isRefreshing = pulled && state.refreshing
                    }
                }
                launch {
                    // Sueltos primero, luego cada carpeta con su título (también las vacías, para poder arrastrar a ellas).
                    combine(viewModel.savedPlaces, viewModel.folders) { saved, folders -> saved to folders }
                        .collect { (saved, folders) ->
                            places.submit(saved, folders)
                            placesEmpty.visible = saved.isEmpty() && folders.isEmpty()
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

    /** Opciones de una carpeta: icono, nombre o borrarla (sus sitios quedan sueltos). */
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
                    R.id.folder_delete -> MaterialAlertDialogBuilder(requireContext())
                        .setTitle(getString(R.string.folder_delete_title, folder.name))
                        .setMessage(resources.getQuantityString(R.plurals.folder_delete_message, folder.count, folder.count))
                        .setPositiveButton(R.string.folder_action_delete) { _, _ -> viewModel.deleteFolder(folder.name) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
                true
            }
        }.show()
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
    }
}
