package es.zazamoving.feature.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.SheetColumn
import es.zazamoving.core.ui.R

/** Una opción de "Más info": llamar, la web, otra app de mapas… */
@Immutable
data class InfoOption(@DrawableRes val icon: Int, val label: String, val action: () -> Unit)

/**
 * "Más info" de un sitio: ZazaMoving es para moverse, así que horarios, reseñas o teléfono
 * se miran en otra app. [summary] es lo que dice OpenStreetMap ("L-V 09:00-14:00 · 976…").
 */
@Composable
fun PlaceInfo(name: String, summary: String, options: List<InfoOption>) {
    SheetColumn {
        Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp))
        Text(
            stringResource(R.string.place_info_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        if (summary.isNotEmpty()) {
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
        }
        LazyColumn(Modifier.padding(top = 8.dp)) {
            itemsIndexed(options) { index, option ->
                GroupedRow(index, options.size, onClick = option.action) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp)) {
                        Icon(painterResource(option.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                        Text(option.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        }
    }
}
