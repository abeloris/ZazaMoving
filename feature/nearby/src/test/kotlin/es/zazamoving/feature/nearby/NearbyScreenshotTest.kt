package es.zazamoving.feature.nearby

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.SampleStops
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
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xhdpi")
class NearbyScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun claro() = compose.screenshot("nearby_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                NearbyScreen(NearbyUiState(ready = true, items = SampleStops.items, total = 4), "", NearbyActions())
            }
        }
    }

    @Test
    fun oscuro_sin_resultados() = compose.screenshot("nearby_dark_empty") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                NearbyScreen(
                    NearbyUiState(
                        ready = true,
                        header = NearbyHeader.RESULTS,
                        empty = NearbyEmpty.NoResults,
                        visibleModes = setOf(TransportMode.BUS, TransportMode.TRAM),
                    ),
                    "Calle inventada",
                    NearbyActions(),
                )
            }
        }
    }
}
