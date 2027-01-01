package es.zazamoving.feature.favourites

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.testing.SampleStops
import es.zazamoving.core.testing.screenshot
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.ArrivalSource
import es.zazamoving.core.transport.StopArrivals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
class FavouritesScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val busTimes = StopArrivals(
        SampleStops.bus.key,
        listOf(
            Arrival("32", "Bombarda", ArrivalEstimate.InMinutes(3)),
            Arrival("21", "Academia General Militar", ArrivalEstimate.InMinutes(7)),
            Arrival("35", "Parque Venecia", ArrivalEstimate.InMinutes(12)),
        ),
        emptyList(),
        ArrivalSource.AVANZA_WEB,
    )

    private val stops = FavouriteStopsState(
        cards = listOf(
            FavouriteCard(StopItem(SampleStops.bus, 120.0, favourite = true), LiveTimes(busTimes, loading = false)),
            FavouriteCard(StopItem(SampleStops.bizi, 80.0, favourite = true), null),
            FavouriteCard(StopItem(SampleStops.tram, 190.0, favourite = true), null),
        ),
        total = 3,
        nearbyFirst = true,
        ready = true,
    )

    private val centre = Coordinates(41.6488, -0.8891)
    private val places = PlacesState(
        places = listOf(
            SavedPlace("1", "Casa", centre, icon = "home", address = "Calle Alfonso I · Casco Histórico"),
            SavedPlace("2", "Facultad de Ciencias", centre, icon = "school", folder = "Universidad"),
            SavedPlace("3", "Biblioteca María Moliner", centre, icon = "book", folder = "Universidad"),
        ),
        folders = listOf(PlaceFolder("Universidad", "school"), PlaceFolder("Médicos")),
        ready = true,
    )

    @Test
    fun paradas() = compose.screenshot("favourites_stops_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                FavouritesScreen(FavouritesTab.STOPS, stops, places, "", "", FavouritesActions())
            }
        }
    }

    @Test
    fun ubicaciones() = compose.screenshot("favourites_places_dark") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                FavouritesScreen(FavouritesTab.PLACES, stops, places, "", "", FavouritesActions())
            }
        }
    }

    @Test
    fun vacio() = compose.screenshot("favourites_empty_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                FavouritesScreen(FavouritesTab.STOPS, FavouriteStopsState(ready = true), PlacesState(ready = true), "", "", FavouritesActions())
            }
        }
    }
}
