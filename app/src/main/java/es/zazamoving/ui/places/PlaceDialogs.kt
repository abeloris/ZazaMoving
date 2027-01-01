package es.zazamoving.ui.places

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import es.zazamoving.core.designsystem.component.SheetColumn
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.ui.places.IconPickerDialog
import es.zazamoving.core.ui.places.PlaceEditor
import es.zazamoving.core.ui.places.PlaceIcon
import es.zazamoving.core.ui.places.TextDialog
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.showComposeDialog
import es.zazamoving.ui.common.showComposeSheet
import es.zazamoving.core.ui.R as UiR

/** Diálogos de ubicaciones y carpetas (en Compose, `PlaceEditors`), compartidos por el mapa y Favoritos. */
object PlaceDialogs {

    /**
     * Guarda una ubicación nueva en [position]: pide nombre (propuesto, [name];
     * si se deja vacío, "Ubicación N"), icono y carpeta, y avisa con el nombre
     * elegido en [onSaved].
     */
    fun saveNew(
        activity: ComponentActivity,
        viewModel: MainViewModel,
        position: Coordinates,
        name: String,
        address: String,
        zoom: Double = SavedPlace.DEFAULT_ZOOM,
        onSaved: (String) -> Unit,
    ) {
        val fallback = name.ifBlank { activity.getString(UiR.string.place_default_name, viewModel.savedPlaces.value.size + 1) }
        askPlace(activity, UiR.string.place_new_title, name, SavedPlace.DEFAULT_ICON, fallback, address, "", viewModel.folders.value) { chosen, icon, folder ->
            viewModel.addPlace(chosen, position, zoom, icon, folder, address)
            onSaved(chosen)
        }
    }

    /** Hoja para guardar o editar una ubicación: icono, nombre (vacío = [fallback]) y carpeta. */
    fun askPlace(
        activity: ComponentActivity,
        @StringRes title: Int,
        initialName: String,
        initialIcon: String,
        fallback: String,
        address: String,
        initialFolder: String,
        folders: List<PlaceFolder>,
        onSave: (name: String, icon: String, folder: String) -> Unit,
    ) {
        activity.showComposeSheet { dismiss ->
            SheetColumn {
                PlaceEditor(activity.getString(title), initialName, initialIcon, fallback, address, initialFolder, folders) { name, icon, folder ->
                    onSave(name, icon, folder)
                    dismiss()
                }
            }
        }
    }

    /** Pide un texto corto (nombre de carpeta). Vacío no hace nada. */
    fun askText(activity: ComponentActivity, @StringRes title: Int, initial: String, @StringRes hint: Int, onOk: (String) -> Unit) {
        activity.showComposeDialog { dismiss ->
            TextDialog(activity.getString(title), initial, activity.getString(hint), onDismiss = dismiss) {
                onOk(it)
                dismiss()
            }
        }
    }

    /** Sólo el selector de icono, con "Por defecto" para volver al de carpeta. */
    fun askIcon(activity: ComponentActivity, title: String, initialIcon: String, onPick: (icon: String) -> Unit) {
        activity.showComposeDialog { dismiss ->
            IconPickerDialog(
                title,
                PlaceIcon.entries.firstOrNull { it.key == initialIcon },
                onDismiss = dismiss,
                onDefault = {
                    onPick(PlaceFolder.DEFAULT_ICON)
                    dismiss()
                },
            ) {
                onPick(it.key)
                dismiss()
            }
        }
    }
}
