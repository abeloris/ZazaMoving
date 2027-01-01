package es.zazamoving.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import es.zazamoving.core.designsystem.theme.isPureBlack

/** Una pestaña: icono de contorno y relleno (abierta), y la marca si hay algo nuevo. */
data class TabItem(
    val label: String,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
    val badge: Int = 0,
    /** Lo que lee TalkBack de la marca ("3 avisos nuevos"). */
    val badgeDescription: String = "",
)

/**
 * La barra de pestañas (Material 3 Expressive): en la abierta, el icono relleno sobre la
 * píldora. Sin hueco para la barra del sistema: lo pone quien la contiene.
 */
@Composable
fun TabBar(items: List<TabItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    ShortNavigationBar(modifier, containerColor = tabBarColor(), windowInsets = WindowInsets(0)) {
        items.forEachIndexed { index, item ->
            val isSelected = index == selected
            ShortNavigationBarItem(
                selected = isSelected,
                onClick = { onSelect(index) },
                icon = {
                    BadgedBox(
                        badge = {
                            if (item.badge > 0) {
                                Badge(Modifier.semantics { contentDescription = item.badgeDescription }) { Text(item.badge.toString()) }
                            }
                        },
                    ) {
                        Icon(painterResource(if (isSelected) item.selectedIcon else item.icon), contentDescription = null)
                    }
                },
                label = { Text(item.label) },
            )
        }
    }
}

/** El fondo de la barra de pestañas: con negro puro, negro. */
@Composable
fun tabBarColor(): Color =
    if (MaterialTheme.colorScheme.isPureBlack) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer
