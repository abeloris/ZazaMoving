package es.zazamoving.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Título grande de cada pantalla (Cerca, Favoritos, Avisos, Ajustes). */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 12.dp)
            .semantics { heading() },
    )
}

/** Bloque redondeado sobre el fondo (grupos de ajustes), con las mismas esquinas que las tarjetas de las listas. */
@Composable
fun SettingsGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CardSidePadding),
    ) {
        Column(content = content)
    }
}

/**
 * Forma de una fila en una lista agrupada: la primera y la última con las esquinas de
 * fuera grandes (20 dp) y las de dentro pequeñas (4 dp), con 2 dp entre filas.
 */
fun groupedShape(index: Int, count: Int, outer: Int = 20, inner: Int = 4): Shape =
    groupedShape(index == 0, index == count - 1, outer, inner)

fun groupedShape(first: Boolean, last: Boolean, outer: Int = 20, inner: Int = 4): Shape {
    val top = if (first) outer else inner
    val bottom = if (last) outer else inner
    return RoundedCornerShape(topStart = top.dp, topEnd = top.dp, bottomStart = bottom.dp, bottomEnd = bottom.dp)
}

/** Separación entre filas de una lista agrupada. */
val GroupedRowGap = Arrangement.spacedBy(2.dp)
