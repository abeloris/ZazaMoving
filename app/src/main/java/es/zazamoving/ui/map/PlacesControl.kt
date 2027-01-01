package es.zazamoving.ui.map

import androidx.activity.ComponentActivity
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.places.byFolder
import es.zazamoving.core.ui.places.PlaceIcon
import es.zazamoving.feature.map.MapControlsState
import es.zazamoving.feature.map.PlaceButton
import es.zazamoving.feature.map.PlacePicker
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.showComposeSheet
import es.zazamoving.core.designsystem.R as DR
import es.zazamoving.core.ui.R as UiR

/**
 * El botón de ubicaciones del mapa y lo que abre: la lista de ubicaciones guardadas o, con
 * "ubicaciones como botones", una columna de botones (con carpetas) que se pliega y
 * despliega. Rellena [controls]; vive lo que la vista del mapa.
 */
class PlacesControl(
    private val activity: ComponentActivity,
    private val controls: MapControlsState,
    private val viewModel: MainViewModel,
    private val onPlace: (SavedPlace) -> Unit,
    private val onHint: (String, Int) -> Unit,
    private val onSaveView: () -> Unit,
) {
    var places: List<SavedPlace> = emptyList()
    var asButtons = false
    var collapsed = false

    /** En la pantalla de bloqueo: ni botón ni ubicaciones guardadas a la vista. */
    var hidden = false

    /** Carpeta abierta en la columna de botones; null = la vista de arriba (sueltos y carpetas). */
    private var openFolder: String? = null

    /** Toque en el botón de ubicaciones: en modo botones pliega o despliega; si no, abre la lista. */
    fun onButtonTapped() {
        if (asButtons && places.isNotEmpty()) viewModel.setPlacesCollapsed(!collapsed) else showPicker()
    }

    fun render() {
        controls.placesHidden = hidden
        controls.placesAsButtons = asButtons
        val show = asButtons && places.isNotEmpty() && !collapsed
        controls.placesExpanded = show
        // Al plegar se vuelve arriba; una carpeta que ya no existe (se vació o renombró) se cierra.
        if (!show || openFolder !in mapFolders()) openFolder = null
        // Plegada, los botones se quedan para que se vean al desvanecerse.
        if (show || controls.placeButtons.isEmpty()) controls.placeButtons = buttons()
        controls.placesPage = openFolder.orEmpty()
    }

    /**
     * Arriba del todo: los sitios sueltos y un botón por carpeta. Dentro de una carpeta: sus
     * sitios y uno para volver. Con muchos no caben: las primeras y uno que abre la lista.
     */
    private fun buttons(): List<PlaceButton> {
        val folder = openFolder
        fun place(place: SavedPlace) = PlaceButton("p:${place.id}", PlaceIcon.of(place.icon).drawable, place.name, PlaceButton.Kind.PLACE) { onPlace(place) }
        val entries = if (folder == null) {
            places.filter { it.folder.isEmpty() }.map(::place) + mapFolders().map { name ->
                PlaceButton("f:$name", PlaceIcon.folderDrawable(viewModel.folderIcon(name)), name, PlaceButton.Kind.FOLDER) { openPlaceFolder(name) }
            }
        } else {
            places.filter { it.folder == folder }.map(::place)
        }
        val shown = if (entries.size <= MAX_BUTTONS) {
            entries
        } else {
            val total = if (folder == null) places.size else places.count { it.folder == folder }
            entries.take(MAX_BUTTONS - 1) +
                PlaceButton("all", DR.drawable.ic_list, activity.getString(UiR.string.places_show_all, total), PlaceButton.Kind.FOLDER) { showPicker(folder) }
        }
        val back = folder?.let {
            PlaceButton("back", DR.drawable.ic_arrow_back, activity.getString(UiR.string.places_folder_back), PlaceButton.Kind.BACK) { openPlaceFolder(null) }
        }
        return shown + listOfNotNull(back)
    }

    /** Carpetas con algún sitio, en el orden de Favoritos (las vacías no se enseñan en el mapa). */
    private fun mapFolders(): List<String> =
        places.byFolder(viewModel.folderNames).map { it.first }.filter { it.isNotEmpty() }

    /** Entra en una carpeta de la columna de botones (o vuelve arriba con null). */
    private fun openPlaceFolder(folder: String?) {
        openFolder = folder
        controls.placeButtons = buttons()
        controls.placesPage = folder.orEmpty()
        folder?.let { onHint(it, PlaceIcon.folderDrawable(viewModel.folderIcon(it))) }
    }

    /** La lista de ubicaciones, en una hoja; [folder] la abre con esa carpeta abierta. */
    fun showPicker(folder: String? = null) {
        controls.placesListOpen = true
        val current = places
        activity.showComposeSheet(onDismiss = { controls.placesListOpen = false }) { dismiss ->
            PlacePicker(
                places = current,
                folderOrder = viewModel.folderNames,
                folderIcon = { PlaceIcon.folderDrawable(viewModel.folderIcon(it)) },
                onPlace = { place ->
                    dismiss()
                    onPlace(place)
                },
                onSaveView = {
                    dismiss()
                    onSaveView()
                },
                startFolder = folder,
            )
        }
    }

    private companion object {
        /** Botones como mucho en la columna (por nivel); con más, el último abre la lista. */
        const val MAX_BUTTONS = 8
    }
}
