package es.zazamoving.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.net.CallRecord
import es.zazamoving.core.net.CallResult
import es.zazamoving.core.net.Service
import es.zazamoving.core.net.ServiceStats
import es.zazamoving.core.testing.screenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1000dp-xhdpi")
class ConnectionScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = 1_767_268_800_000L

    private fun call(service: Service, result: CallResult, ago: Long) =
        CallRecord(service, "https://${service.host}/…", result, 420, now - ago)

    private val state = ConnectionUiState(
        services = listOf(
            ServiceStats(
                Service.PORTAL_TRAM,
                calls = 6,
                failures = 6,
                consecutiveFailures = 6,
                last = call(Service.PORTAL_TRAM, CallResult.Empty, 20_000),
                lastFailure = call(Service.PORTAL_TRAM, CallResult.Empty, 20_000),
                recentDurations = listOf(400, 500),
            ),
            ServiceStats(
                Service.AVANZA_TIMES,
                calls = 14,
                last = call(Service.AVANZA_TIMES, CallResult.Ok(200, 3_200), 8_000),
                lastSuccessMillis = now - 8_000,
                recentDurations = listOf(900, 1100),
            ),
            ServiceStats(
                Service.BIZI_GBFS,
                calls = 4,
                last = call(Service.BIZI_GBFS, CallResult.Ok(200, 48_000), 60_000),
                lastSuccessMillis = now - 60_000,
                recentDurations = listOf(300),
            ),
        ),
        nowMillis = now,
    )

    @Test
    fun diagnostico() = compose.screenshot("connection_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                ConnectionScreen(state, {}, {})
            }
        }
    }
}
