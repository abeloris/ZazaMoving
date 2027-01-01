package es.zazamoving.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.R
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h700dp-xhdpi")
class MapCardsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val start = 1_767_268_800_000L
    private val here = Coordinates(41.6488, -0.8891)

    private fun leg(mode: LegMode, from: Int, to: Int, line: String? = null) = Leg(
        mode = mode,
        from = LegPlace("Plaza de España", here),
        to = LegPlace("Romareda", here),
        startMillis = start + from * 60_000L,
        endMillis = start + to * 60_000L,
        distanceMeters = 300.0,
        line = line,
        headsign = "Mago de Oz",
        intermediateStops = 5,
        realTime = false,
        shape = emptyList(),
    )

    private val journey = Journey(listOf(leg(LegMode.WALK, 0, 4), leg(LegMode.TRAM, 5, 17, "L1"), leg(LegMode.WALK, 17, 21)))

    private fun capture(name: String, dark: Boolean, setup: MapCardsState.() -> Unit) = compose.screenshot(name) {
        ZazaMovingTheme(darkTheme = dark) {
            Box(Modifier.fillMaxSize().background(if (dark) Color(0xFF2B2B2B) else Color(0xFFEDEAE6))) {
                MapCards(MapCardsState().apply(setup), MapCardsActions(), Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    @Test
    fun route() = capture("map_card_route", dark = false) {
        route = RouteCard(journey, emptyMap(), "Romareda", navigating = false, locked = false, nav = null)
        stepsOpen = true
    }

    @Test
    fun navigating() = capture("map_card_nav", dark = true) {
        route = RouteCard(
            journey,
            emptyMap(),
            "Romareda",
            navigating = true,
            locked = false,
            nav = NavCard(
                arrival = "Llegada 12:21",
                remaining = "Quedan 14 min",
                mode = LegMode.TRAM,
                instruction = "Bájate en Romareda",
                detail = "4 paradas · 12:17",
                board = null,
                stops = Timeline(
                    listOf(
                        Timeline.Row("Plaza de España", "Anterior", Timeline.Dot.PASSED, false),
                        Timeline.Row("Plaza Aragón", "Próxima", Timeline.Dot.NEXT, false),
                        Timeline.Row("Gran Vía", null, Timeline.Dot.NORMAL, false),
                        Timeline.Row("2 paradas más", null, Timeline.Dot.NONE, true),
                        Timeline.Row("Romareda", "Bájate en 5 paradas", Timeline.Dot.ALIGHT, true),
                    ),
                ),
            ),
        )
    }

    @Test
    fun bike() = capture("map_card_bike", dark = false) {
        route = RouteCard(
            journey,
            emptyMap(),
            "Romareda",
            navigating = true,
            locked = false,
            nav = NavCard(
                arrival = "Llegada 12:21",
                remaining = "Quedan 14 min",
                mode = LegMode.BIZI,
                instruction = "Deja la bici en Romareda",
                detail = "1,2 km · 8 anclajes libres",
                biziSince = System.currentTimeMillis() - 312_000,
                biziCost = "0 €",
                board = BoardButton("He dejado la bici", R.drawable.ic_parking),
            ),
        )
    }

    @Test
    fun picked() = capture("map_card_picked", dark = true) {
        picked = PickedCard("Mercado Central", "Avenida César Augusto · Casco Histórico", "L-S 08:00-14:30 · Accesible", canSave = true)
    }

    @Test
    fun line() = capture("map_card_line", dark = false) {
        line = LineCard("35", Color(0xFFD32F2F), "Línea 35", "Hacia Parque Goya · Hacia Vía Hispanidad")
    }
}
