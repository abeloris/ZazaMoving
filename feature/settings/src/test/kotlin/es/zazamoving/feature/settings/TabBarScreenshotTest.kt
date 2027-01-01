package es.zazamoving.feature.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.R
import es.zazamoving.core.designsystem.component.TabBar
import es.zazamoving.core.designsystem.component.TabItem
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La barra de pestañas (vive en designsystem; la captura va aquí, con las demás). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h120dp-xhdpi")
class TabBarScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val items = listOf(
        TabItem("Mapa", R.drawable.ic_tab_map, R.drawable.ic_tab_map_filled),
        TabItem("Cerca", R.drawable.ic_tab_nearby, R.drawable.ic_tab_nearby_filled),
        TabItem("Favoritos", R.drawable.ic_tab_favourites, R.drawable.ic_tab_favourites_filled),
        TabItem("Avisos", R.drawable.ic_tab_alerts, R.drawable.ic_tab_alerts_filled, badge = 3),
        TabItem("Ajustes", R.drawable.ic_tab_settings, R.drawable.ic_tab_settings_filled),
    )

    @Test
    fun claro() = compose.screenshot("tabs_light") {
        ZazaMovingTheme(darkTheme = false) { TabBar(items, selected = 0, onSelect = {}) }
    }

    @Test
    fun oscuro() = compose.screenshot("tabs_dark") {
        ZazaMovingTheme(darkTheme = true) { TabBar(items, selected = 2, onSelect = {}) }
    }
}
