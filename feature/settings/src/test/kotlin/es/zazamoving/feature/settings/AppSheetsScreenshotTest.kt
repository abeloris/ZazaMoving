package es.zazamoving.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.screenshot
import es.zazamoving.core.update.AppRelease
import es.zazamoving.data.UpdateState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h700dp-xhdpi")
class AppSheetsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val notes = listOf("Los minutos del tranvía, a la hora.", "Bizi ya no propone estaciones sin bicis.")

    @Test
    fun novedades() = compose.screenshot("whats_new_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                WhatsNewSheet("1.0.6", notes, listOf(PastVersion("1.0.5", listOf("Actualizaciones desde la app."))), onClose = {})
            }
        }
    }

    @Test
    fun actualizacion() = compose.screenshot("update_dark") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                UpdateSheet(AppRelease("1.0.6", notes, "", 21_000_000), "21 MB", UpdateState.Downloading(40), needsPermission = true, onLater = {}, onUpdate = {})
            }
        }
    }
}
