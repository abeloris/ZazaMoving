package es.zazamoving.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.R
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.screenshot
import es.zazamoving.core.transport.TransportMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h320dp-xhdpi")
class MapTopBarScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun capture(name: String, dark: Boolean) = compose.screenshot(name) {
        val state = MapTopState().apply {
            visibleModes = setOf(TransportMode.BIZI, TransportMode.BUS)
            status = StatusPill(text = "12:34")
            connection = "Tranvía sin datos"
            hint = MapHint("Mostrando anclajes libres", R.drawable.ic_parking)
        }
        ZazaMovingTheme(darkTheme = dark) {
            Box(Modifier.fillMaxSize().background(if (dark) Color(0xFF2B2B2B) else Color(0xFFEDEAE6))) {
                MapTopBar(state, MapTopActions())
            }
        }
    }

    @Test
    fun light() = capture("map_top_light", dark = false)

    @Test
    fun dark() = capture("map_top_dark", dark = true)
}
