package es.zazamoving.feature.nearby

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.component.ScreenList
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.designsystem.component.SearchField
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.ui.ModeFilters
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.StopRowContent
import es.zazamoving.core.ui.Texts
import kotlinx.coroutines.flow.distinctUntilChanged
import es.zazamoving.core.designsystem.R as DR

@Composable
fun NearbyRoute(viewModel: NearbyViewModel, onOpenStop: (StopKey) -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    NearbyScreen(
        state = state,
        query = query,
        actions = NearbyActions(
            query = viewModel::setQuery,
            mode = viewModel::setModeVisible,
            refresh = viewModel::refresh,
            loadMore = viewModel::loadMore,
            open = onOpenStop,
            favourite = viewModel::toggleFavourite,
        ),
        modifier = modifier,
    )
}

class NearbyActions(
    val query: (String) -> Unit = {},
    val mode: (TransportMode, Boolean) -> Unit = { _, _ -> },
    val refresh: () -> Unit = {},
    val loadMore: () -> Unit = {},
    val open: (StopKey) -> Unit = {},
    val favourite: (StopKey) -> Unit = {},
)

/** Título, buscador y filtros fijos arriba; debajo, la lista (tirar para actualizar). */
@Composable
fun NearbyScreen(state: NearbyUiState, query: String, actions: NearbyActions, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    // Nueva búsqueda o modos distintos: otra vez desde arriba.
    var filter by remember { mutableStateOf(query to state.visibleModes) }
    LaunchedEffect(query, state.visibleModes) {
        val now = query to state.visibleModes
        if (now != filter) {
            filter = now
            list.scrollToItem(0)
        }
    }
    LaunchedEffect(list, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - NearbyViewModel.PRELOAD }
            .distinctUntilChanged()
            .collect { nearEnd -> if (nearEnd) actions.loadMore() }
    }
    Column(modifier) {
        ScreenTitle(stringResource(R.string.nav_list))
        SearchField(query, actions.query, stringResource(R.string.search_hint))
        Spacer(Modifier.height(10.dp))
        ModeFilters(state.visibleModes, actions.mode)
        ScreenList(refreshing = state.refreshing, onRefresh = actions.refresh, state = list) {
            if (!state.ready) return@ScreenList
            item(key = "header", contentType = "header") {
                ListHeader(
                    title = when (state.header) {
                        NearbyHeader.NEARBY -> stringResource(R.string.list_header_nearby)
                        NearbyHeader.NO_LOCATION -> stringResource(R.string.list_header_no_location)
                        NearbyHeader.RESULTS -> pluralStringResource(R.plurals.list_header_results, state.total, state.total)
                    },
                )
            }
            state.empty?.let { empty ->
                item(key = "empty", contentType = "empty") {
                    EmptyTile(
                        text = when (empty) {
                            is NearbyEmpty.Failed -> Texts.error(LocalContext.current, empty.error)
                            NearbyEmpty.NoResults -> stringResource(R.string.search_no_results)
                            NearbyEmpty.NoStops -> stringResource(R.string.list_empty)
                        },
                        icon = painterResource(
                            when (empty) {
                                is NearbyEmpty.Failed -> DR.drawable.ic_warning
                                NearbyEmpty.NoResults -> DR.drawable.ic_search
                                NearbyEmpty.NoStops -> DR.drawable.ic_location_searching
                            },
                        ),
                    )
                }
            }
            itemsIndexed(state.items, key = { _, item -> item.stop.key.encode() }, contentType = { _, _ -> "stop" }) { index, item ->
                GroupedRow(index, state.items.size, onClick = { actions.open(item.stop.key) }) {
                    StopRowContent(item, onFavourite = { actions.favourite(item.stop.key) })
                }
            }
        }
    }
}
