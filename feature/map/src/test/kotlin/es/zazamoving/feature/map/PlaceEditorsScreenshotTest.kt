package es.zazamoving.feature.map

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import es.zazamoving.core.designsystem.component.SheetColumn
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.testing.screenshot
import es.zazamoving.core.ui.places.IconPickerDialog
import es.zazamoving.core.ui.places.PlaceEditor
import es.zazamoving.core.ui.places.PlaceIcon
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h800dp-xhdpi")
class PlaceEditorsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun editor() = compose.screenshot("place_editor") {
        ZazaMovingTheme(darkTheme = false) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                SheetColumn {
                    PlaceEditor(
                        "Guardar ubicación",
                        "Mercado Central",
                        "shopping",
                        "Ubicación 4",
                        "Avenida César Augusto · Casco Histórico",
                        "Compras",
                        listOf(PlaceFolder("Universidad", "school"), PlaceFolder("Compras")),
                    ) { _, _, _ -> }
                }
            }
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun icons() {
        compose.setContent {
            ZazaMovingTheme(darkTheme = true) { IconPickerDialog("Icono de la carpeta", PlaceIcon.of("home"), {}, onDefault = {}) {} }
        }
        captureScreenRoboImage("build/screenshots/place_icons.png")
    }
}
