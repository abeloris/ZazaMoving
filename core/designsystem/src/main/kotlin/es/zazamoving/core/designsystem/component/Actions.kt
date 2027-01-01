package es.zazamoving.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import es.zazamoving.core.designsystem.R

/** Una opción de un menú ⋮. */
class MenuAction(val label: String, val onClick: () -> Unit)

/** Botón ⋮ con su menú (paradas, ubicaciones, carpetas, secciones). */
@Composable
fun OverflowMenu(actions: List<MenuAction>, contentDescription: String?, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** "¿Quitar…?", "¿Borrar…?": se pregunta antes de lo que hace desaparecer algo. */
@Composable
fun ConfirmDialog(
    title: String,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
    neutral: Pair<String, () -> Unit>? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = {
            Row {
                neutral?.let { (label, action) ->
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                        onDismiss()
                        action()
                    }) { Text(label) }
                }
                TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text(dismiss) }
            }
        },
    )
}

/**
 * Mientras se arrastra, un marco discontinuo del color del tema con fondo suave enseña
 * hasta dónde se puede soltar: de la primera fila de [keys] a la última (un extremo fuera
 * de la pantalla queda abierto).
 */
fun Modifier.dragZone(list: LazyListState, keys: () -> List<Any>, active: () -> Boolean, color: Color): Modifier = drawBehind {
    if (!active()) return@drawBehind
    val wanted = keys()
    if (wanted.isEmpty()) return@drawBehind
    val first = wanted.first()
    val last = wanted.last()
    val visible = list.layoutInfo.visibleItemsInfo.filter { it.key in wanted.toSet() }
    if (visible.isEmpty()) return@drawBehind
    val outset = 6.dp.toPx()
    val side = CardSidePadding.toPx() - outset
    val top = visible.firstOrNull { it.key == first }?.offset?.toFloat()?.minus(outset) ?: -outset * 4
    val bottom = visible.lastOrNull { it.key == last }?.let { (it.offset + it.size).toFloat() + outset } ?: size.height + outset * 4
    val corner = CornerRadius(26.dp.toPx())
    val topLeft = Offset(side, top)
    val area = Size(size.width - 2 * side, bottom - top)
    drawRoundRect(color.copy(alpha = 0.08f), topLeft, area, corner)
    drawRoundRect(
        color,
        topLeft,
        area,
        corner,
        style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
    )
}

/** Un aviso con un solo botón ("Aceptar"). */
@Composable
fun InfoDialog(title: String, text: String, ok: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text(ok) } },
    )
}
