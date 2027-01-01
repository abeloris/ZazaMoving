package es.zazamoving.ui.common

import androidx.activity.ComponentActivity
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/**
 * Hojas y diálogos que se abren desde fuera de una pantalla (el mapa, los diálogos de
 * ubicaciones, importar, novedades…). Los pinta [AppOverlaysHost], encima de todo.
 */
class AppOverlays {
    internal class Item(val sheet: Boolean, val onDismiss: () -> Unit, val content: @Composable (dismiss: () -> Unit) -> Unit) {
        /** Cierra con la animación de la hoja; la pone [AppOverlaysHost]. */
        var close: () -> Unit = {}
    }

    internal val items = mutableStateListOf<Item>()

    internal fun remove(item: Item) {
        if (items.remove(item)) item.onDismiss()
    }

    /** Una hoja de abajo, ya abierta del todo. Devuelve cómo cerrarla. */
    fun sheet(onDismiss: () -> Unit = {}, content: @Composable (dismiss: () -> Unit) -> Unit): () -> Unit {
        val item = Item(sheet = true, onDismiss, content)
        items += item
        return { item.close() }
    }

    /** Un diálogo (`AlertDialog`…): [content] lo dibuja y recibe cómo cerrarlo. */
    fun dialog(onDismiss: () -> Unit = {}, content: @Composable (dismiss: () -> Unit) -> Unit): () -> Unit {
        val item = Item(sheet = false, onDismiss, content)
        item.close = { remove(item) }
        items += item
        return { item.close() }
    }
}

/** La actividad que pinta [AppOverlays] (MainActivity). */
interface HasOverlays {
    val overlays: AppOverlays
}

/** Una hoja de abajo con contenido de Compose; [content] recibe cómo cerrarla. */
fun ComponentActivity.showComposeSheet(onDismiss: () -> Unit = {}, content: @Composable (dismiss: () -> Unit) -> Unit): () -> Unit =
    (this as HasOverlays).overlays.sheet(onDismiss, content)

/** Un diálogo de Compose (`AlertDialog`…) desde fuera de una pantalla; [content] recibe cómo cerrarlo. */
fun ComponentActivity.showComposeDialog(onDismiss: () -> Unit = {}, content: @Composable (dismiss: () -> Unit) -> Unit): () -> Unit =
    (this as HasOverlays).overlays.dialog(onDismiss, content)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppOverlaysHost(overlays: AppOverlays) {
    overlays.items.toList().forEach { item ->
        key(item) {
            if (item.sheet) Sheet(overlays, item) else item.content(item.close)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(overlays: AppOverlays, item: AppOverlays.Item) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    item.close = { scope.launch { state.hide() }.invokeOnCompletion { overlays.remove(item) } }
    // El asa la pone el contenido (SheetColumn), como en las hojas de las pantallas.
    ModalBottomSheet(
        onDismissRequest = { overlays.remove(item) },
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
    ) { item.content(item.close) }
}
