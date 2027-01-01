package es.zazamoving.feature.stop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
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
@Config(sdk = [35], qualifiers = "w411dp-h1100dp-xhdpi")
class StopDetailScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = 1_767_268_800_000L

    private val bus = StopDetailState(
        stop = SampleStops.bus,
        favourite = true,
        arrivals = StopArrivals(
            SampleStops.bus.key,
            listOf(
                Arrival("32", "Bombarda", ArrivalEstimate.InMinutes(3), accessible = true),
                Arrival("21", "Academia General Militar", ArrivalEstimate.InMinutes(7)),
                Arrival("35", "Parque Venecia", ArrivalEstimate.InMinutes(12)),
            ),
            emptyList(),
            ArrivalSource.AVANZA_WEB,
        ),
        arrivalsFetchedAt = now,
        alerts = listOf(
            ServiceAlert(
                id = "b1",
                source = AlertSource.BUS,
                title = "Desvío por la San Silvestre",
                body = "Las líneas afectadas se desvían por Conde Aranda.",
                lines = listOf("32", "35"),
                publishedAt = now - 3_600_000L,
            ),
        ),
    )

    @Test
    fun bus() = compose.screenshot("stop_bus_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                StopDetailScreen(bus, {}, {}, StopDetailNavigation(showOnMap = {}), nowMillis = now)
            }
        }
    }

    @Test
    fun bizi() = compose.screenshot("stop_bizi_dark") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                StopDetailScreen(StopDetailState(stop = SampleStops.bizi), {}, {}, StopDetailNavigation(), nowMillis = now)
            }
        }
    }
}
