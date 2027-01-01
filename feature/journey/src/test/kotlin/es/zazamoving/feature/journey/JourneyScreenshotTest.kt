package es.zazamoving.feature.journey

import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.testing.screenshot
import es.zazamoving.data.places.PlacePoint
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xhdpi")
class JourneyScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val start = 1_767_268_800_000L
    private val here = Coordinates(41.6488, -0.8891)
    private fun place(name: String) = LegPlace(name, here)
    private fun leg(mode: LegMode, from: Int, to: Int, line: String? = null, estimated: Boolean = false) = Leg(
        mode = mode,
        from = place("Plaza de España"),
        to = place("Romareda"),
        startMillis = start + from * 60_000L,
        endMillis = start + to * 60_000L,
        distanceMeters = 300.0,
        line = line,
        headsign = "Mago de Oz",
        intermediateStops = 5,
        realTime = false,
        shape = emptyList(),
        estimated = estimated,
    )

    private val journeys = listOf(
        Journey(listOf(leg(LegMode.WALK, 0, 4), leg(LegMode.TRAM, 5, 17, "L1"), leg(LegMode.WALK, 17, 21))),
        Journey(listOf(leg(LegMode.WALK, 0, 3), leg(LegMode.BUS, 6, 20, "35", estimated = true), leg(LegMode.WALK, 20, 24))),
        Journey(listOf(leg(LegMode.WALK, 0, 2), leg(LegMode.BIZI, 2, 14), leg(LegMode.WALK, 14, 16))),
    )

    @Test
    fun opciones() = compose.screenshot("journey_light") {
        ZazaMovingTheme(darkTheme = false) {
            JourneyScreen(
                JourneyState(
                    from = PlacePoint.myLocation("Mi ubicación"),
                    to = PlacePoint("Estadio de la Romareda", "", here),
                    all = journeys,
                ),
                emptyMap(),
                JourneyActions(),
                JourneyNavigation(),
            )
        }
    }
}
