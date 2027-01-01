package es.zazamoving.feature.favourites

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.ConfirmDialog
import es.zazamoving.core.designsystem.component.ConnectedChoice
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.component.MenuAction
import es.zazamoving.core.designsystem.component.OverflowMenu
import es.zazamoving.core.designsystem.component.ScreenList
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.designsystem.component.SearchField
import es.zazamoving.core.designsystem.component.dragZone
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.places.PlaceAvatar
import es.zazamoving.core.ui.places.PlaceIcon
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import es.zazamoving.core.designsystem.R as DR

/** Lo que Favoritos pide fuera de la pantalla: otras pantallas, diálogos de ubicaciones y ficheros. */
class FavouritesNavigation(
    val openStop: (StopKey) -> Unit = {},
    val showStopOnMap: (StopKey) -> Unit = {},
    val directionsToStop: (Stop) -> Unit = {},
    val openPlace: (SavedPlace) -> Unit = {},
    val directionsToPlace: (SavedPlace) -> Unit = {},
    val editPlace: (SavedPlace) -> Unit = {},
    val addPlace: () -> Unit = {},
    val newFolder: () -> Unit = {},
    val folderIcon: (PlaceFolder) -> Unit = {},
    val renameFolder: (PlaceFolder) -> Unit = {},
    val importPlaces: () -> Unit = {},
    val exportPlaces: (folder: String?) -> Unit = {},
)

@Composable
fun FavouritesRoute(viewModel: FavouritesViewModel, navigation: FavouritesNavigation, modifier: Modifier = Modifier) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val stops by viewModel.stops.collectAsStateWithLifecycle()
    val places by viewModel.places.collectAsStateWithLifecycle()
    val stopQuery by viewModel.stopQuery.collectAsStateWithLifecycle()
    val placeQuery by viewModel.placeQuery.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.notices.collect { notice ->
            val (text, undo) = when (notice) {
                is Notice.Text -> notice.text to null
                is Notice.PlaceDeleted -> context.getString(R.string.place_deleted, notice.name) to notice.undo
                is Notice.FolderDeleted -> context.getString(R.string.folder_deleted, notice.name) to notice.undo
                Notice.SortedMine -> context.getString(R.string.favourite_sorted_mine) to null
            }
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = undo?.let { context.getString(R.string.undo) },
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }
    FavouritesScreen(
        tab = tab,
        stops = stops,
        places = places,
        stopQuery = stopQuery,
        placeQuery = placeQuery,
        snackbar = snackbar,
        actions = FavouritesActions(viewModel, navigation),
        modifier = modifier,
    )
}

/** Todo lo que se puede hacer en Favoritos. */
class FavouritesActions(
    val tab: (FavouritesTab) -> Unit = {},
    val stopQuery: (String) -> Unit = {},
    val placeQuery: (String) -> Unit = {},
    val refresh: () -> Unit = {},
    val nearbyFirst: (Boolean) -> Unit = {},
    val reorderStops: (List<String>) -> Unit = {},
    val unfavourite: (StopKey) -> Unit = {},
    val reorderPlaces: (List<Pair<String, String>>) -> Unit = {},
    val orderFolders: (List<String>) -> Unit = {},
    val deleteFolder: (String) -> Unit = {},
    val deleteFolderWithPlaces: (String) -> Unit = {},
    val deletePlace: (SavedPlace) -> Unit = {},
    val navigation: FavouritesNavigation = FavouritesNavigation(),
) {
    constructor(viewModel: FavouritesViewModel, navigation: FavouritesNavigation) : this(
        tab = viewModel::setTab,
        stopQuery = viewModel::setStopQuery,
        placeQuery = viewModel::setPlaceQuery,
        refresh = viewModel::refresh,
        nearbyFirst = viewModel::setNearbyFirst,
        reorderStops = viewModel::reorderStops,
        unfavourite = viewModel::toggleFavourite,
        reorderPlaces = viewModel::reorderPlaces,
        orderFolders = viewModel::orderFolders,
        deleteFolder = viewModel::deleteFolder,
        deleteFolderWithPlaces = viewModel::deleteFolderWithPlaces,
        deletePlace = viewModel::removePlace,
        navigation = navigation,
    )
}

/** Lo que se está preguntando antes de hacerlo. */
private sealed interface Asking {
    data class Unfavourite(val item: StopItem) : Asking
    data class DeletePlace(val place: SavedPlace) : Asking
    data class DeleteFolder(val folder: PlaceFolder, val count: Int) : Asking
}

@Composable
fun FavouritesScreen(
    tab: FavouritesTab,
    stops: FavouriteStopsState,
    places: PlacesState,
    stopQuery: String,
    placeQuery: String,
    actions: FavouritesActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    // Cada pestaña recuerda hasta dónde se había bajado.
    val stopList = rememberLazyListState()
    val placeList = rememberLazyListState()
    var asking by remember { mutableStateOf<Asking?>(null) }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle(stringResource(R.string.nav_favourites))
            ConnectedChoice(
                options = FavouritesTab.entries,
                selected = tab,
                onSelect = actions.tab,
                label = { stringResource(if (it == FavouritesTab.STOPS) R.string.favourites_tab_stops else R.string.favourites_tab_places) },
                modifier = Modifier.padding(bottom = 4.dp),
            )
            when (tab) {
                FavouritesTab.STOPS -> StopsTab(stops, stopQuery, stopList, actions) { asking = Asking.Unfavourite(it) }
                FavouritesTab.PLACES -> PlacesTab(
                    places,
                    placeQuery,
                    placeList,
                    actions,
                    onDeletePlace = { asking = Asking.DeletePlace(it) },
                    onDeleteFolder = { folder, count -> asking = Asking.DeleteFolder(folder, count) },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    when (val question = asking) {
        is Asking.Unfavourite -> ConfirmDialog(
            title = stringResource(R.string.favourite_remove_title, question.item.stop.name),
            confirm = stringResource(R.string.favourite_remove_action),
            dismiss = stringResource(R.string.cancel),
            onConfirm = { actions.unfavourite(question.item.stop.key) },
            onDismiss = { asking = null },
        )
        is Asking.DeletePlace -> ConfirmDialog(
            title = stringResource(R.string.place_delete_title, question.place.name),
            confirm = stringResource(R.string.place_delete),
            dismiss = stringResource(R.string.cancel),
            onConfirm = { actions.deletePlace(question.place) },
            onDismiss = { asking = null },
        )
        // Una carpeta vacía se borra sin más; con sitios, se elige si se borran también (y se puede deshacer).
        is Asking.DeleteFolder -> if (question.count == 0) {
            ConfirmDialog(
                title = stringResource(R.string.folder_delete_title, question.folder.name),
                confirm = stringResource(R.string.folder_action_delete),
                dismiss = stringResource(R.string.cancel),
                onConfirm = { actions.deleteFolder(question.folder.name) },
                onDismiss = { asking = null },
            )
        } else {
            ConfirmDialog(
                title = stringResource(R.string.folder_delete_title, question.folder.name),
                text = pluralStringResource(R.plurals.folder_delete_choice, question.count, question.count),
                confirm = stringResource(R.string.folder_delete_with_places),
                dismiss = stringResource(R.string.cancel),
                neutral = stringResource(R.string.folder_delete_only) to { actions.deleteFolder(question.folder.name) },
                onConfirm = { actions.deleteFolderWithPlaces(question.folder.name) },
                onDismiss = { asking = null },
            )
        }
        null -> Unit
    }
}

/** El buscador de una pestaña, solo con bastantes cosas; al ocultarse deja de filtrar. */
private fun LazyListScope.searchItem(show: Boolean, query: String, onQuery: (String) -> Unit, hint: @Composable () -> String) {
    if (!show) return
    item(key = "search", contentType = "search") {
        SearchField(query, onQuery, hint(), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StopsTab(
    state: FavouriteStopsState,
    query: String,
    list: LazyListState,
    actions: FavouritesActions,
    onUnfavourite: (StopItem) -> Unit,
) {
    val showSearch = state.total >= PlaceList.SEARCH_FROM
    LaunchedEffect(showSearch) { if (!showSearch && query.isNotEmpty()) actions.stopQuery("") }
    // Mientras se arrastra, el orden es el de la pantalla; lo que llega se enseña al soltar.
    var cards by remember { mutableStateOf(state.cards) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(state.cards) { if (!dragging) cards = state.cards }
    val haptics = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val fromIndex = cards.indexOfFirst { it.item.stop.key.encode() == from.key }
        val toIndex = cards.indexOfFirst { it.item.stop.key.encode() == to.key }
        if (fromIndex >= 0 && toIndex >= 0) cards = cards.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
    }
    val zoneColor = MaterialTheme.colorScheme.primary
    ScreenList(
        refreshing = state.refreshing,
        onRefresh = actions.refresh,
        state = list,
        modifier = Modifier.dragZone(list, { cards.map { it.item.stop.key.encode() } }, { dragging }, zoneColor),
    ) {
        searchItem(showSearch, query, actions.stopQuery) { stringResource(R.string.favourites_search_hint) }
        item(key = "header", contentType = "header") {
            ListHeader(
                title = if (state.total == 0) {
                    stringResource(R.string.favourites_section_stops)
                } else {
                    pluralStringResource(R.plurals.favourite_stops_count, state.total, state.total)
                },
                trailing = if (cards.size >= 2) {
                    { SortButton(state.nearbyFirst) { actions.nearbyFirst(!state.nearbyFirst) } }
                } else {
                    null
                },
            )
        }
        if (state.ready && state.total == 0) {
            item(key = "empty", contentType = "empty") {
                EmptyTile(stringResource(R.string.favourites_empty), icon = painterResource(DR.drawable.ic_star_border))
            }
        }
        val canDrag = cards.size > 1 && !isSearching(query)
        items(cards, key = { it.item.stop.key.encode() }, contentType = { "stop" }) { card ->
            ReorderableItem(reorder, key = card.item.stop.key.encode(), enabled = canDrag) { isDragging ->
                val lift by animateFloatAsState(if (isDragging) 6f else 0f, label = "lift")
                val stop = card.item.stop
                // Cada favorita, su propia tarjeta, separadas por un hueco.
                GroupedRow(
                    first = true,
                    last = true,
                    gapAbove = if (card == cards.first()) 0.dp else 10.dp,
                    onClick = { actions.navigation.openStop(stop.key) },
                    modifier = Modifier.longPressDraggableHandle(
                        enabled = canDrag,
                        onDragStarted = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragging = true
                        },
                        onDragStopped = {
                            dragging = false
                            val order = cards.map { it.item.stop.key.encode() }
                            if (order != state.cards.map { it.item.stop.key.encode() }) actions.reorderStops(order)
                        },
                    ),
                    shadowElevation = lift.dp,
                ) {
                    FavouriteStopContent(
                        card,
                        menu = listOf(
                            MenuAction(stringResource(R.string.show_on_map)) { actions.navigation.showStopOnMap(stop.key) },
                            MenuAction(stringResource(R.string.directions)) { actions.navigation.directionsToStop(stop) },
                            MenuAction(stringResource(R.string.favourite_remove)) { onUnfavourite(card.item) },
                        ),
                    )
                }
            }
        }
    }
}

/** "Cercanía" / "Tu orden": tocarlo cambia (al arrastrar una, pasa a ser "tu orden"). */
@Composable
private fun SortButton(nearbyFirst: Boolean, onClick: () -> Unit) {
    val order = stringResource(if (nearbyFirst) R.string.favourite_sort_nearby else R.string.favourite_sort_mine)
    val description = stringResource(R.string.favourite_sort_description, order)
    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) {
        Icon(painterResource(DR.drawable.ic_sort), contentDescription = null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(order)
    }
}

@Composable
private fun PlacesTab(
    state: PlacesState,
    query: String,
    list: LazyListState,
    actions: FavouritesActions,
    onDeletePlace: (SavedPlace) -> Unit,
    onDeleteFolder: (PlaceFolder, Int) -> Unit,
) {
    val showSearch = state.places.size >= PlaceList.SEARCH_FROM
    LaunchedEffect(showSearch) { if (!showSearch && query.isNotEmpty()) actions.placeQuery("") }
    var toggled by rememberSaveable { mutableStateOf(setOf<String>()) }
    var dragged by remember { mutableStateOf<PlaceRow?>(null) }
    val built = remember(state, query, toggled, dragged is PlaceRow.Folder) {
        placeRows(state.places, state.folders, query, toggled, allCollapsed = dragged is PlaceRow.Folder)
    }
    var rows by remember { mutableStateOf(built) }
    LaunchedEffect(built) { if (dragged == null || dragged is PlaceRow.Folder) rows = built }
    val haptics = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val moving = dragged ?: return@rememberReorderableLazyListState
        val fromIndex = rows.indexOfFirst { it.key == from.key }
        val toIndex = rows.indexOfFirst { it.key == to.key }
        if (fromIndex >= 0 && toIndex >= 0 && rows.canDrop(moving, toIndex)) {
            rows = rows.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }
    val searching = isSearching(query)
    val zoneColor = MaterialTheme.colorScheme.primary
    fun dropped() {
        val row = dragged ?: return
        dragged = null
        if (row is PlaceRow.Folder) {
            actions.orderFolders(rows.filterIsInstance<PlaceRow.Folder>().map { it.name })
        } else {
            actions.reorderPlaces(rows.placeOrder())
        }
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier
            .fillMaxSize()
            .dragZone(list, { rows.map { it.key } }, { dragged != null }, zoneColor),
    ) {
        searchItem(showSearch, query, actions.placeQuery) { stringResource(R.string.favourites_search_hint) }
        item(key = "header", contentType = "header") {
            ListHeader(
                title = if (state.places.isEmpty()) {
                    stringResource(R.string.saved_places)
                } else {
                    pluralStringResource(R.plurals.places_count, state.places.size, state.places.size)
                },
                trailing = {
                    OverflowMenu(
                        listOf(
                            MenuAction(stringResource(R.string.places_action_import), actions.navigation.importPlaces),
                            MenuAction(stringResource(R.string.places_action_export)) { actions.navigation.exportPlaces(null) },
                        ),
                        stringResource(R.string.places_more),
                    )
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = actions.navigation.addPlace) {
                        Icon(painterResource(DR.drawable.ic_add), contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.place_add_short))
                    }
                },
            )
        }
        when {
            state.ready && state.places.isEmpty() && state.folders.isEmpty() -> item(key = "empty", contentType = "empty") {
                EmptyTile(stringResource(R.string.places_empty), icon = painterResource(DR.drawable.ic_bookmark))
            }
            searching && rows.isEmpty() -> item(key = "no_results", contentType = "empty") {
                EmptyTile(stringResource(R.string.places_no_results), icon = painterResource(DR.drawable.ic_search))
            }
        }
        items(rows.size, key = { rows[it].key }, contentType = { rows[it]::class.simpleName }) { index ->
            val row = rows[index]
            val group = rows.groupOf(index)
            val first = index == 0 || rows.groupOf(index - 1) != group
            val last = index == rows.lastIndex || rows.groupOf(index + 1) != group
            val movable = !searching && (row is PlaceRow.Place || row is PlaceRow.Folder)
            // Con una carpeta cogida solo se puede soltar sobre carpetas.
            val target = dragged?.let { it !is PlaceRow.Folder || row is PlaceRow.Folder } ?: true
            ReorderableItem(reorder, key = row.key, enabled = !searching && target) { isDragging ->
                val lift by animateFloatAsState(if (isDragging) 6f else 0f, label = "lift")
                val handle = Modifier.longPressDraggableHandle(
                    enabled = movable,
                    onDragStarted = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragged = row
                    },
                    onDragStopped = { dropped() },
                )
                val gap = if (first && index > 0) 12.dp else 0.dp
                when (row) {
                    is PlaceRow.Place -> GroupedRow(first, last, handle, gapAbove = gap, onClick = { actions.navigation.openPlace(row.place) }, shadowElevation = lift.dp) {
                        PlaceRowContent(row, actions, onDeletePlace)
                    }
                    is PlaceRow.Folder -> GroupedRow(
                        first,
                        last,
                        handle,
                        gapAbove = gap,
                        onClick = { toggled = if (row.name in toggled) toggled - row.name else toggled + row.name },
                        shadowElevation = lift.dp,
                    ) {
                        FolderRowContent(row, actions, onDeleteFolder)
                    }
                    is PlaceRow.EmptyFolder -> GroupedRow(first, last, gapAbove = gap) {
                        Text(
                            text = stringResource(R.string.folder_empty_drop),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
        if (!searching && state.ready) {
            item(key = "new_folder", contentType = "new_folder") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = actions.navigation.newFolder, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(painterResource(DR.drawable.ic_create_new_folder), contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.folder_new))
                    }
                    // Cómo ordenar, solo cuando hay algo que ordenar.
                    if (state.places.size >= 2) {
                        Text(
                            text = stringResource(R.string.places_drag_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceRowContent(row: PlaceRow.Place, actions: FavouritesActions, onDelete: (SavedPlace) -> Unit) {
    val place = row.place
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 4.dp),
    ) {
        PlaceAvatar(PlaceIcon.of(place.icon).drawable, folder = false)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Al buscar, también la carpeta en la que está.
            val detail = listOf(row.folder, place.address).filter { it.isNotEmpty() }.joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = { actions.navigation.directionsToPlace(place) }) {
            Icon(
                painterResource(DR.drawable.ic_directions),
                contentDescription = stringResource(R.string.place_directions, place.name),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        OverflowMenu(
            listOf(
                MenuAction(stringResource(R.string.place_action_edit)) { actions.navigation.editPlace(place) },
                MenuAction(stringResource(R.string.place_delete)) { onDelete(place) },
            ),
            stringResource(R.string.favourite_options),
        )
    }
}

@Composable
private fun FolderRowContent(row: PlaceRow.Folder, actions: FavouritesActions, onDelete: (PlaceFolder, Int) -> Unit) {
    val chevron by animateFloatAsState(if (row.expanded) 180f else 0f, label = "chevron")
    val description = stringResource(if (row.expanded) R.string.folder_collapse else R.string.folder_expand, row.name)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 4.dp)
            .semantics { contentDescription = description },
    ) {
        PlaceAvatar(PlaceIcon.folderDrawable(row.folder.icon), folder = true)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.folder_places, row.count, row.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            painterResource(DR.drawable.ic_expand_more),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(chevron),
        )
        OverflowMenu(
            listOf(
                MenuAction(stringResource(R.string.folder_action_icon)) { actions.navigation.folderIcon(row.folder) },
                MenuAction(stringResource(R.string.folder_action_rename)) { actions.navigation.renameFolder(row.folder) },
                MenuAction(stringResource(R.string.folder_action_export)) { actions.navigation.exportPlaces(row.name) },
                MenuAction(stringResource(R.string.folder_action_delete)) { onDelete(row.folder, row.count) },
            ),
            stringResource(R.string.favourite_options),
        )
    }
}

/** Icono de 40 dp en su forma y color (sitios redondos, carpetas cuadradas). */
