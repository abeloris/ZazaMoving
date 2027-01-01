package es.zazamoving.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.R
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h640dp-xhdpi")
class MapControlsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val centre = Coordinates(41.65, -0.88)
    private val places = listOf(
        SavedPlace("1", "Casa", centre, icon = "home"),
        SavedPlace("2", "Facultad de Ciencias", centre, icon = "school", folder = "Universidad"),
        SavedPlace("3", "Biblioteca María Moliner", centre, icon = "book", folder = "Universidad"),
        SavedPlace("4", "Centro de salud", centre, icon = "hospital"),
    )

    private fun controls(name: String, dark: Boolean, expanded: Boolean, heading: Boolean) = compose.screenshot(name) {
        val state = MapControlsState().apply {
            placesAsButtons = true
            placesExpanded = expanded
            placeButtons = listOf(
                PlaceButton("1", R.drawable.ic_place_home, "Casa", PlaceButton.Kind.PLACE) {},
                PlaceButton("f", R.drawable.ic_folder, "Universidad", PlaceButton.Kind.FOLDER) {},
            )
            riding = expanded
            headingMode = heading
            bearing = 35f
            centred = heading
        }
        ZazaMovingTheme(darkTheme = dark) {
            Box(Modifier.fillMaxSize().background(if (dark) Color(0xFF2B2B2B) else Color(0xFFEDEAE6))) {
                MapControls(state, MapControlsActions(), Modifier.align(Alignment.BottomEnd))
            }
        }
    }

    @Test
    fun light() = controls("map_controls_light", dark = false, expanded = true, heading = false)

    @Test
    fun dark() = controls("map_controls_dark", dark = true, expanded = false, heading = true)

    @Test
    fun picker() = compose.screenshot("map_places_picker") {
        ZazaMovingTheme(darkTheme = false) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                PlacePicker(places, listOf("Universidad"), { R.drawable.ic_folder }, {}, {})
            }
        }
    }

    @Test
    fun info() = compose.screenshot("map_place_info") {
        ZazaMovingTheme(darkTheme = true) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                PlaceInfo(
                    "Mercado Central",
                    "L-S 08:00-14:30 · 976 28 17 55 · Accesible",
                    listOf(
                        InfoOption(R.drawable.ic_phone, "Llamar al 976 28 17 55") {},
                        InfoOption(R.drawable.ic_map, "Abrir en otra app de mapas") {},
                        InfoOption(R.drawable.ic_share, "Compartir") {},
                    ),
                )
            }
        }
    }
}
