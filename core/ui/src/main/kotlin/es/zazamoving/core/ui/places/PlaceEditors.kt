package es.zazamoving.core.ui.places

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.ui.R
import es.zazamoving.core.designsystem.R as DR

/**
 * Guardar o editar una ubicación: icono, nombre (vacío = [fallback]) y carpeta. Es el
 * contenido de una hoja; el teclado sale abierto.
 */
@Composable
fun PlaceEditor(
    title: String,
    initialName: String,
    initialIcon: String,
    fallback: String,
    address: String,
    initialFolder: String,
    folders: List<PlaceFolder>,
    onSave: (name: String, icon: String, folder: String) -> Unit,
) {
    val clean = SavedPlace.cleanName(initialName)
    var name by remember { mutableStateOf(TextFieldValue(clean, TextRange(clean.length))) }
    var icon by rememberSaveable { mutableStateOf(PlaceIcon.of(initialIcon).key) }
    var options by remember { mutableStateOf(folders) }
    var folder by rememberSaveable { mutableStateOf(initialFolder.takeIf { f -> folders.any { it.name == f } }.orEmpty()) }
    var pickingIcon by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val save = { onSave(name.text.trim().ifEmpty { fallback }, icon, folder) }
    val keyboard = LocalSoftwareKeyboardController.current
    // El teclado, abierto ya: se abre para poner el nombre.
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }

    Column {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
        if (address.isNotBlank()) {
            Text(address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 24.dp, top = 16.dp)) {
            val iconLabel = stringResource(R.string.place_pick_icon)
            Surface(
                onClick = {
                    focusManager.clearFocus()
                    pickingIcon = true
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(56.dp)
                    .semantics { contentDescription = iconLabel },
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(PlaceIcon.of(icon).drawable), contentDescription = null) }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.text.length <= SavedPlace.MAX_NAME_LENGTH) name = it },
                label = { Text(stringResource(R.string.place_name_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
                    .focusRequester(focus),
            )
        }
        Text(
            stringResource(R.string.place_save_in),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp),
        )
        // Con muchas carpetas la lista se desplaza y el botón sigue a la vista.
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.35f).dp
        val rows = buildList {
            add(Triple("", DR.drawable.ic_bookmark, stringResource(R.string.place_no_folder)))
            options.forEach { add(Triple(it.name, PlaceIcon.folderDrawable(it.icon), it.name)) }
        }
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState()),
        ) {
            rows.forEachIndexed { index, (key, drawable, label) ->
                FolderChoice(drawable, label, checked = key == folder, first = index == 0, last = false) { folder = key }
            }
            FolderChoice(DR.drawable.ic_create_new_folder, stringResource(R.string.folder_new), checked = false, first = false, last = true, action = true) {
                newFolder = true
            }
        }
        Button(
            shapes = ButtonDefaults.shapes(),
            onClick = save,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        ) {
            Text(stringResource(R.string.save))
        }
    }

    if (pickingIcon) {
        IconPickerDialog(stringResource(R.string.place_icon_title), PlaceIcon.of(icon), onDismiss = { pickingIcon = false }) {
            icon = it.key
            pickingIcon = false
        }
    }
    if (newFolder) {
        TextDialog(stringResource(R.string.folder_new), "", stringResource(R.string.folder_name_hint), onDismiss = { newFolder = false }) { typed ->
            val cleaned = SavedPlace.cleanName(typed)
            if (options.none { it.name == cleaned }) options = options + PlaceFolder(cleaned)
            folder = cleaned
            newFolder = false
        }
    }
}

/** Una opción de "Guardar en"; [action] es "Nueva carpeta" (en el color del tema). */
@Composable
private fun FolderChoice(
    @DrawableRes icon: Int,
    label: String,
    checked: Boolean,
    first: Boolean,
    last: Boolean,
    action: Boolean = false,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    GroupedRow(
        first,
        last,
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.semantics { selected = checked },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 52.dp).padding(start = 16.dp, end = 12.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = if (checked || action) accent else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (action) accent else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            )
            if (checked) Icon(painterResource(DR.drawable.ic_check), contentDescription = null, tint = accent)
        }
    }
}

/** Pide un texto corto (nombre de carpeta). Vacío no hace nada. */
@Composable
fun TextDialog(title: String, initial: String, hint: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    val ok = { text.text.trim().takeIf { it.isNotEmpty() }?.let(onOk) ?: onDismiss() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.text.length <= SavedPlace.MAX_NAME_LENGTH) text = it },
                label = { Text(hint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { ok() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { ok() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Selector de icono por apartados, con el elegido relleno y a la vista. Tocar un icono lo
 * elige; [onDefault] añade "Por defecto" (volver al icono de carpeta).
 */
@Composable
fun IconPickerDialog(
    title: String,
    initial: PlaceIcon?,
    onDismiss: () -> Unit,
    onDefault: (() -> Unit)? = null,
    onPick: (PlaceIcon) -> Unit,
) {
    val titles = remember { PlaceIcon.sections.associate { (label, first) -> first to label } }
    val grid = rememberLazyGridState()
    LaunchedEffect(initial) {
        initial?.let { chosen ->
            // Cada título ocupa una celda de la rejilla: se cuentan para llegar al elegido.
            val index = PlaceIcon.entries.indexOf(chosen) + PlaceIcon.entries.take(PlaceIcon.entries.indexOf(chosen) + 1).count { it in titles }
            grid.scrollToItem((index - ICONS_PER_ROW * 2).coerceAtLeast(0))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyVerticalGrid(
                GridCells.Fixed(ICONS_PER_ROW),
                state = grid,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp),
            ) {
                PlaceIcon.entries.forEach { icon ->
                    titles[icon]?.let { label ->
                        item(span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                            )
                        }
                    }
                    item(contentType = "icon") { IconChoice(icon, icon == initial) { onPick(icon) } }
                }
            }
        },
        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        dismissButton = onDefault?.let { default ->
            {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = default) { Text(stringResource(R.string.folder_icon_default)) }
            }
        },
    )
}

@Composable
private fun IconChoice(icon: PlaceIcon, chosen: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(icon.label)
    Box(contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (chosen) colors.primary else colors.surfaceContainerHigh,
            contentColor = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
            border = if (chosen) null else BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier
                .size(44.dp)
                .semantics {
                    contentDescription = label
                    selected = chosen
                },
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon.drawable), contentDescription = null, modifier = Modifier.size(24.dp)) }
        }
    }
}

private const val ICONS_PER_ROW = 6
