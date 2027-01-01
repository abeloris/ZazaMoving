package es.zazamoving.ui.favourites

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import es.zazamoving.core.ui.Texts
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.feature.favourites.FavouritesNavigation
import es.zazamoving.feature.favourites.FavouritesRoute
import es.zazamoving.feature.favourites.FavouritesViewModel
import es.zazamoving.ui.AppState
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.Overlay
import es.zazamoving.ui.PlaceRequest
import es.zazamoving.ui.StopSheet
import es.zazamoving.ui.Visible
import es.zazamoving.ui.places.PlaceDialogs
import es.zazamoving.ui.places.PlaceImporter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import es.zazamoving.core.ui.R as UiR

private const val KMZ_MIME = "application/vnd.google-earth.kmz"

/**
 * La pestaña Favoritos (pantalla en feature:favourites) y lo que sale de ella: el mapa,
 * "Cómo llegar", los diálogos de ubicaciones y los ficheros.
 */
@Composable
fun FavouritesTab(activity: MainActivity, state: AppState, viewModel: FavouritesViewModel = hiltViewModel()) {
    Visible(viewModel::setVisible)
    val main = activity.viewModel
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Importar ubicaciones de un fichero (GPX, KML o KMZ, p. ej. exportado de CoMaps).
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) activity.importPlaces(uri)
    }

    // Carpeta que se está exportando ("" = todas), mientras se elige dónde guardar.
    var exporting by rememberSaveable { mutableStateOf("") }

    fun export(uri: Uri, folder: String?) {
        val bytes = viewModel.exportPlaces(folder) ?: return
        val app = context.applicationContext
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false)
            }
            viewModel.notify(app.getString(if (ok) UiR.string.export_done else UiR.string.export_failed))
        }
    }

    // Exportar a KMZ: copia de seguridad, o para llevarlas a CoMaps u Organic Maps.
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(KMZ_MIME)) { uri ->
        if (uri != null) export(uri, exporting.ifEmpty { null })
    }

    // El sitio elegido en el buscador, para guardarlo.
    ResultEffect<PlacePoint>(PlaceRequest.FAVOURITES.name, LocalResultEventBus.current) { point ->
        val position = point.position ?: main.currentLocation ?: return@ResultEffect
        val name = if (point.isMyLocation) "" else point.name
        PlaceDialogs.saveNew(activity, main, position, name, PlacePoint.addressOf(point, context.getString(UiR.string.map_point))) { saved ->
            viewModel.notify(context.getString(UiR.string.place_saved, saved))
        }
    }

    FavouritesRoute(
        viewModel,
        FavouritesNavigation(
            openStop = { state.stopSheet = StopSheet(it.encode(), fromMap = false) },
            showStopOnMap = { activity.showOnMap(it.encode()) },
            directionsToStop = { stop -> activity.openJourney(to = PlacePoint(stop.name, Texts.summary(context, stop), stop.position)) },
            openPlace = { activity.showPlaceOnMap(it) },
            directionsToPlace = { place -> activity.openJourney(to = PlacePoint(place.name, place.address, place.position, savedId = place.id)) },
            editPlace = { place ->
                PlaceDialogs.askPlace(activity, UiR.string.place_rename_title, place.name, place.icon, place.name, place.address, place.folder, main.folders.value) { name, icon, folder ->
                    main.updatePlace(place.id, name, icon, folder)
                }
            },
            addPlace = { state.open(Overlay.Search(PlaceRequest.FAVOURITES, context.getString(UiR.string.search_place_hint), allowMyLocation = true)) },
            newFolder = { PlaceDialogs.askText(activity, UiR.string.folder_new, "", UiR.string.folder_name_hint) { main.addFolder(it) } },
            folderIcon = { folder ->
                PlaceDialogs.askIcon(activity, context.getString(UiR.string.folder_icon_title, folder.name), folder.icon) { main.setFolderIcon(folder.name, it) }
            },
            renameFolder = { folder ->
                PlaceDialogs.askText(activity, UiR.string.folder_action_rename, folder.name, UiR.string.folder_name_hint) { main.renameFolder(folder.name, it) }
            },
            importPlaces = { pickFile.launch(PlaceImporter.MIME_TYPES) },
            exportPlaces = { folder ->
                if (viewModel.exportPlaces(folder) == null) {
                    viewModel.notify(context.getString(UiR.string.export_nothing))
                } else {
                    exporting = folder.orEmpty()
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    saveFile.launch(context.getString(UiR.string.export_file_name, folder ?: date) + ".kmz")
                }
            },
        ),
    )
}
