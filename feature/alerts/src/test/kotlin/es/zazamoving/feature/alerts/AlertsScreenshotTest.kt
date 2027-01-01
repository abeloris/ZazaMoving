package es.zazamoving.feature.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import es.zazamoving.core.DataError
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.testing.screenshot
import es.zazamoving.core.ui.alerts.AlertCard
import es.zazamoving.core.ui.alerts.AlertDetail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xhdpi")
class AlertsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = 1_767_268_800_000L // 2026-01-01 12:00 UTC

    private val tram = ServiceAlert(
        id = "t1",
        source = AlertSource.TRAM,
        title = "Obras en Plaza de España",
        body = "Los tranvías no paran en Plaza de España hasta el lunes. Usa César Augusto o Plaza del Pilar.",
        stops = listOf("Plaza de España"),
    )

    private val bus = List(3) { i ->
        ServiceAlert(
            id = "b$i",
            source = AlertSource.BUS,
            title = listOf("Desvío por la San Silvestre", "Corte en el paseo de la Independencia", "Manifestación en la plaza de Aragón")[i],
            body = "Las líneas afectadas se desvían por Conde Aranda y Cesar Augusto mientras dure el corte. Las paradas provisionales están señalizadas.",
            lines = listOf(listOf("21", "22", "23", "32", "33", "35", "38", "39", "40", "41", "42", "Ci1", "Ci2"), listOf("30", "31"), listOf("34"))[i],
            publishedAt = now - i * 86_400_000L,
            url = "https://example.org",
        )
    }

    private val state = AlertsUiState(
        sections = listOf(
            AlertsSection(AlertSource.TRAM, listOf(AlertCard.of(tram)), SectionContent.ALERTS, fetchedAt = now),
            AlertsSection(
                AlertSource.BUS,
                bus.map { AlertCard.of(it, setOf("32", "30")) }.sortedByDescending { it.yours },
                SectionContent.ALERTS,
                fetchedAt = now,
                error = DataError.Timeout,
            ),
        ),
        nowMillis = now,
    )

    @Test
    fun claro() = compose.screenshot("alerts_light") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) { AlertsScreen(state, {}, {}) }
        }
    }

    @Test
    fun oscuro_sin_datos() = compose.screenshot("alerts_dark_empty") {
        ZazaMovingTheme(darkTheme = true) {
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                AlertsScreen(
                    AlertsUiState(
                        listOf(
                            AlertsSection(AlertSource.TRAM, emptyList(), SectionContent.NONE, fetchedAt = now),
                            AlertsSection(AlertSource.BUS, emptyList(), SectionContent.NEVER_LOADED, error = DataError.Offline),
                        ),
                        now,
                    ),
                    {},
                    {},
                )
            }
        }
    }

    @Test
    fun ficha() = compose.screenshot("alert_detail") {
        ZazaMovingTheme(darkTheme = false) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) { AlertDetail(bus[0], now, {}) }
        }
    }
}
