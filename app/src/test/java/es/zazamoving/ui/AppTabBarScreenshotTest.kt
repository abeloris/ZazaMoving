package es.zazamoving.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La barra de pestañas: las cinco, con la abierta rellena y la marca de avisos nuevos. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h200dp-xhdpi", application = Application::class)
class AppTabBarScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun capture(name: String, dark: Boolean, pureBlack: Boolean = false) = compose.screenshot(name) {
        ZazaMovingTheme(darkTheme = dark, pureBlack = pureBlack) {
            Column {
                Box(Modifier.weight(1f).fillMaxWidth())
                AppTabBar(AppTab.FAVOURITES, alertsBadge = 2, onSelect = {})
            }
        }
    }

    @Test
    fun light() = capture("tab_bar_light", dark = false)

    @Test
    fun dark() = capture("tab_bar_dark", dark = true)

    @Test
    fun pureBlack() = capture("tab_bar_pure_black", dark = true, pureBlack = true)
}
