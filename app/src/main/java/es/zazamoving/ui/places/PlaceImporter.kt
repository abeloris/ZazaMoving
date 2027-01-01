package es.zazamoving.ui.places

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import es.zazamoving.R
import es.zazamoving.core.designsystem.component.ConfirmDialog
import es.zazamoving.core.designsystem.component.InfoDialog
import es.zazamoving.core.places.ImportPlan
import es.zazamoving.core.places.PlaceFiles
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.showComposeDialog
import es.zazamoving.ui.map.MapStyleLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import es.zazamoving.core.ui.R as UiR

/**
 * Importa ubicaciones de un fichero GPX, KML o KMZ (lo que exportan CoMaps,
 * Organic Maps y otras apps de mapas). Cada lista va a su carpeta. Antes de
 * guardar nada enseña cuántas entran y cuántas se quedan fuera.
 */
object PlaceImporter {

    /** Tipos para el selector de ficheros. Muchos gestores dan los GPX como octet-stream. */
    val MIME_TYPES = arrayOf(
        "application/gpx+xml",
        "application/vnd.google-earth.kml+xml",
        "application/vnd.google-earth.kmz",
        "application/octet-stream",
        "application/xml",
        "text/xml",
        "application/zip",
    )

    private class TooBig : Exception()

    /**
     * Lee [uri] y pregunta antes de guardar. [onDone] recibe lo importado
     * (sólo si se importa algo), para poder deshacerlo.
     */
    suspend fun import(context: ComponentActivity, viewModel: MainViewModel, uri: Uri, onDone: (ImportPlan) -> Unit) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = read(context, uri)
                PlaceFiles.read(bytes, displayName(context, uri))
            }
        }
        val imported = result.getOrNull()
        if (imported == null) {
            val message = if (result.exceptionOrNull() is TooBig) UiR.string.import_too_big else UiR.string.import_unreadable
            context.showComposeDialog { dismiss ->
                InfoDialog(context.getString(UiR.string.import_title), context.getString(message), context.getString(android.R.string.ok), dismiss)
            }
            return
        }
        val plan = viewModel.planImport(imported, MapStyleLoader.TILES_AREA, context.getString(UiR.string.import_unnamed))
        val title = context.getString(UiR.string.import_title)
        val text = summary(context, plan)
        context.showComposeDialog { dismiss ->
            if (plan.places.isEmpty()) {
                InfoDialog(title, text, context.getString(android.R.string.ok), dismiss)
            } else {
                ConfirmDialog(
                    title = title,
                    text = text,
                    confirm = context.getString(UiR.string.import_action),
                    dismiss = context.getString(UiR.string.cancel),
                    onConfirm = {
                        viewModel.importPlaces(plan)
                        onDone(plan)
                    },
                    onDismiss = dismiss,
                )
            }
        }
    }

    private fun summary(context: Context, plan: ImportPlan): String {
        val res = context.resources
        return buildList {
            if (plan.places.isEmpty()) {
                add(context.getString(UiR.string.import_nothing))
            } else {
                add(res.getQuantityString(UiR.plurals.import_count, plan.places.size, plan.places.size))
                if (plan.newFolders.isNotEmpty()) add(context.getString(UiR.string.import_new_folders, plan.newFolders.joinToString(", ") { "«$it»" }))
            }
            if (plan.outside > 0) add(res.getQuantityString(UiR.plurals.import_outside, plan.outside, plan.outside))
            if (plan.duplicates > 0) add(res.getQuantityString(UiR.plurals.import_duplicates, plan.duplicates, plan.duplicates))
        }.joinToString("\n\n")
    }

    private fun read(context: Context, uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri) ?: error("sin datos")
        return input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                if (out.size() + n > PlaceFiles.MAX_BYTES) throw TooBig()
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    /** El nombre del fichero ("Bares.kmz"), para la carpeta si el fichero no trae lista. */
    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}
