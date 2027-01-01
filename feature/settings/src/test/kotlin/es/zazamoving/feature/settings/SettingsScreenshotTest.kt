package es.zazamoving.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xhdpi")
class SettingsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun claro() = compose.screenshot("settings_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                SettingsScreen(SettingsUiState(), "1.0.6", UpdatesUi(null, false), SettingsActions())
            }
        }
    }

    @Test
    fun oscuro() = compose.screenshot("settings_dark") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                SettingsScreen(SettingsUiState(diagnostics = true), "1.0.6", UpdatesUi("1.0.7", false), SettingsActions())
            }
        }
    }

    @Test
    fun negroPuro() = compose.screenshot("settings_pure_black") {
        ZazaMovingTheme(darkTheme = true, pureBlack = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                SettingsScreen(SettingsUiState(themeMode = ThemeMode.DARK, pureBlack = true), "1.0.6", UpdatesUi(null, false), SettingsActions())
            }
        }
    }
}
