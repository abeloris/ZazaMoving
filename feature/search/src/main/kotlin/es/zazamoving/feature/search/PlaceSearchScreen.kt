package es.zazamoving.feature.search

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.CardSidePadding
import es.zazamoving.core.designsystem.component.SearchField
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.Texts
import es.zazamoving.core.ui.color
import es.zazamoving.core.ui.icon
import es.zazamoving.core.ui.places.PlaceIcon
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.core.designsystem.R as DR

@Composable
fun PlaceSearchRoute(viewModel: PlaceSearchViewModel, hint: String, onBack: () -> Unit, onChoose: (PlacePoint) -> Unit) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    PlaceSearchScreen(query, state, hint, viewModel::setQuery, viewModel::submit, onBack, onChoose)
}

/** A pantalla completa sobre lo que la abrió: el buscador arriba y los resultados debajo. */
@Composable
fun PlaceSearchScreen(
    query: String,
    state: PlaceSearchUiState,
    hint: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onChoose: (PlacePoint) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    Surface(modifier.fillMaxSize()) {
        // Las barras del sistema y el teclado ya los deja fuera la actividad (overlay_host): aquí se contarían dos veces.
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = CardSidePadding - 4.dp, top = 8.dp)) {
                IconButton(onClick = {
                    keyboard?.hide()
                    onBack()
                }) {
                    Icon(painterResource(DR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                }
                SearchField(
                    query,
                    onQuery,
                    hint,
                    Modifier
                        .weight(1f)
                        .focusRequester(focus),
                    onSearch = onSubmit,
                    horizontalPadding = 0.dp,
                )
            }
            LinearWavyProgressIndicator(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CardSidePadding, vertical = 8.dp)
                    .alpha(if (state.loading) 1f else 0f),
            )
            state.status?.let { status ->
                Text(
                    text = when (status) {
                        SearchStatus.NothingFound -> stringResource(R.string.search_nothing)
                        SearchStatus.SharedNotFound -> stringResource(R.string.shared_not_found)
                        is SearchStatus.Failed -> Texts.error(context, status.error)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = CardSidePadding, vertical = 4.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
                // Sin claves: dos direcciones pueden llamarse igual y estar en el mismo sitio.
                items(state.hits, contentType = { it::class }) { hit ->
                    val point = hit.point(context)
                    HitRow(hit, point) {
                        keyboard?.hide()
                        onChoose(point)
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(hit: SearchHit, point: PlacePoint, onClick: () -> Unit) {
    val (icon, tint) = when (hit) {
        SearchHit.MyLocation -> DR.drawable.ic_my_location to null
        is SearchHit.Saved -> PlaceIcon.of(hit.place.icon).drawable to MaterialTheme.colorScheme.primary
        is SearchHit.StopHit -> hit.stop.mode.icon to hit.stop.mode.color()
        is SearchHit.Address, is SearchHit.Shared -> DR.drawable.ic_place to null
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = CardSidePadding, vertical = 8.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Column(Modifier.padding(start = 16.dp)) {
            Text(point.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (point.detail.isNotEmpty()) {
                Text(
                    point.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Lo que se devuelve al elegir. */
private fun SearchHit.point(context: Context): PlacePoint = when (this) {
    SearchHit.MyLocation -> PlacePoint.myLocation(context.getString(R.string.search_my_location))
    is SearchHit.Saved -> PlacePoint(place.name, context.getString(R.string.search_saved), place.position)
    is SearchHit.StopHit -> PlacePoint(stop.name, Texts.summary(context, stop), stop.position)
    is SearchHit.Address -> PlacePoint(result.name, result.detail, result.position, osmRef = result.osmRef)
    is SearchHit.Shared -> point
}
