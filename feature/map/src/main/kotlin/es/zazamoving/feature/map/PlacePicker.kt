package es.zazamoving.feature.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.SearchField
import es.zazamoving.core.designsystem.component.SheetColumn
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.PlaceListRow
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.places.PlaceAvatar
import es.zazamoving.core.ui.places.PlaceIcon
import es.zazamoving.core.designsystem.R as DR

/**
 * Lista de ubicaciones del mapa: un toque y la cámara va allí. Pensada para muchas: carpetas
 * plegables y buscador sin tildes. [startFolder] la abre con esa carpeta abierta (desde la
 * columna de botones).
 */
@Composable
fun PlacePicker(
    places: List<SavedPlace>,
    folderOrder: List<String>,
    folderIcon: (String) -> Int,
    onPlace: (SavedPlace) -> Unit,
    onSaveView: () -> Unit,
    startFolder: String? = null,
) {
    var open by remember { mutableStateOf(startFolder?.let { setOf(it) } ?: PlaceList.initiallyOpen(places)) }
    var query by rememberSaveable { mutableStateOf("") }
    val rows = remember(places, folderOrder, open, query) { PlaceList.rows(places, folderOrder, open, query) }
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        startFolder?.let { name ->
            val index = rows.indexOfFirst { it is PlaceListRow.Folder && it.name == name }
            if (index > 0) list.scrollToItem(index)
        }
    }
    LaunchedEffect(query) { if (query.isNotEmpty()) list.scrollToItem(0) }

    SheetColumn {
        Text(
            stringResource(R.string.saved_places),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        if (places.isEmpty()) {
            EmptyTile(stringResource(R.string.places_none_yet), Modifier.padding(horizontal = CardSidePadding))
        }
        if (places.size >= PlaceList.SEARCH_FROM) {
            SearchField(query, { query = it }, stringResource(R.string.places_search_hint), Modifier.padding(bottom = 8.dp))
        }
        if (places.isNotEmpty() && rows.isEmpty()) {
            Text(
                stringResource(R.string.places_no_results),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
        // Se desplaza dentro; la hoja no pasa de algo más de media pantalla.
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
        LazyColumn(state = list, modifier = Modifier.heightIn(max = maxHeight)) {
            itemsIndexed(rows, key = { _, row -> row.key() }) { index, row ->
                when (row) {
                    is PlaceListRow.Folder -> FolderRow(row, folderIcon(row.name), index, rows.size) {
                        open = if (row.name in open) open - row.name else open + row.name
                    }
                    is PlaceListRow.Place -> PlaceRow(row, index, rows.size) { onPlace(row.place) }
                }
            }
        }
        FilledTonalButton(
            shapes = ButtonDefaults.shapes(),
            onClick = onSaveView,
            modifier = Modifier
                .padding(start = CardSidePadding, end = CardSidePadding, top = 16.dp)
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        ) {
            Icon(painterResource(DR.drawable.ic_bookmark), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.place_save_view), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private fun PlaceListRow.key(): String = when (this) {
    is PlaceListRow.Folder -> "f:$name"
    is PlaceListRow.Place -> "p:${place.id}"
}

@Composable
private fun FolderRow(row: PlaceListRow.Folder, @DrawableRes icon: Int, index: Int, count: Int, onClick: () -> Unit) {
    val description = pluralStringResource(R.plurals.places_folder_toggle, row.count, row.name, row.count)
    GroupedRow(index, count, onClick = onClick, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp)) {
            PlaceAvatar(icon, folder = true)
            Text(
                row.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            )
            Text(
                "${row.count}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Icon(
                painterResource(if (row.open) DR.drawable.ic_expand_less else DR.drawable.ic_expand_more),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlaceRow(row: PlaceListRow.Place, index: Int, count: Int, onClick: () -> Unit) {
    GroupedRow(index, count, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp)) {
            PlaceAvatar(PlaceIcon.of(row.place.icon).drawable, folder = false)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
            ) {
                Text(row.place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (row.folder.isNotEmpty()) {
                    Text(row.folder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}
