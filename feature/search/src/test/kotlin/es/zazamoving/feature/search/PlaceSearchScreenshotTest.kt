package es.zazamoving.feature.search

import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.PlaceResult
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.testing.SampleStops
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h800dp-xhdpi")
class PlaceSearchScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val centre = Coordinates(41.6488, -0.8891)

    private val state = PlaceSearchUiState(
        hits = listOf(
            SearchHit.MyLocation,
            SearchHit.Saved(SavedPlace("1", "Casa", centre, icon = "home")),
            SearchHit.StopHit(SampleStops.tram),
            SearchHit.Address(PlaceResult("Plaza de España", "Zaragoza · Centro", centre)),
        ),
        loading = true,
    )

    @Test
    fun buscar() = compose.screenshot("search_light") {
        ZazaMovingTheme(darkTheme = false) {
            PlaceSearchScreen("pla", state, "Buscar un sitio", {}, {}, {}, {}, autoFocus = false)
        }
    }
}
