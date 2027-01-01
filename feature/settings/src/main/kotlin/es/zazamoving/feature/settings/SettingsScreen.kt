package es.zazamoving.feature.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.zazamoving.core.designsystem.component.ConnectedChoice
import es.zazamoving.core.designsystem.component.ListHeader
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.designsystem.component.SettingDetail
import es.zazamoving.core.designsystem.component.SettingLabel
import es.zazamoving.core.designsystem.component.SettingsDivider
import es.zazamoving.core.designsystem.component.SettingsGroup
import es.zazamoving.core.designsystem.component.SwitchRow
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.settings.ThemeColor
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.label
import es.zazamoving.core.update.AppRelease
import java.util.Locale
import es.zazamoving.core.designsystem.R as DR

/**
 * Ajustes: apariencia arriba (la quiere el usuario a mano), luego rutas, navegación
 * y mapa; diagnóstico y datos al final.
 */
@Composable
fun SettingsRoute(
    onOpenDiagnostics: () -> Unit,
    onShowWhatsNew: () -> Unit,
    onShowUpdate: (AppRelease) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val available by viewModel.available.collectAsStateWithLifecycle()
    val check by viewModel.updateCheck.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(check) {
        when (val result = check) {
            is UpdateCheck.Found -> onShowUpdate(result.release)
            UpdateCheck.UpToDate -> Toast.makeText(context, R.string.update_up_to_date, Toast.LENGTH_SHORT).show()
            UpdateCheck.Failed -> Toast.makeText(context, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
            else -> return@LaunchedEffect
        }
        viewModel.onUpdateCheckShown()
    }
    SettingsScreen(
        state = state,
        versionName = viewModel.versionName,
        updates = if (viewModel.updatesEnabled) UpdatesUi(available?.version, check == UpdateCheck.Checking) else null,
        actions = SettingsActions(
            walkingPace = viewModel::setWalkingPace,
            accessible = viewModel::setAccessible,
            preferBikeLanes = viewModel::setPreferBikeLanes,
            smartBizi = viewModel::setSmartBizi,
            biziPass = viewModel::setBiziPass,
            keepScreenOn = viewModel::setKeepScreenOn,
            hideTabs = viewModel::setHideTabs,
            tilt3d = viewModel::setTilt3d,
            placesAsButtons = viewModel::setPlacesAsButtons,
            showPois = viewModel::setShowPois,
            themeMode = viewModel::setThemeMode,
            themeColor = viewModel::setThemeColor,
            pureBlack = viewModel::setPureBlack,
            diagnostics = viewModel::setDiagnostics,
            openDiagnostics = onOpenDiagnostics,
            whatsNew = onShowWhatsNew,
            autoUpdates = viewModel::setAutoUpdates,
            checkUpdates = viewModel::checkForUpdates,
        ),
        modifier = modifier,
    )
}

/** Buscar actualizaciones (solo en las versiones de GitHub). */
data class UpdatesUi(val availableVersion: String?, val checking: Boolean)

class SettingsActions(
    val walkingPace: (WalkingPace) -> Unit = {},
    val accessible: (Boolean) -> Unit = {},
    val preferBikeLanes: (Boolean) -> Unit = {},
    val smartBizi: (Boolean) -> Unit = {},
    val biziPass: (BiziPass) -> Unit = {},
    val keepScreenOn: (Boolean) -> Unit = {},
    val hideTabs: (Boolean) -> Unit = {},
    val tilt3d: (Boolean) -> Unit = {},
    val placesAsButtons: (Boolean) -> Unit = {},
    val showPois: (Boolean) -> Unit = {},
    val themeMode: (ThemeMode) -> Unit = {},
    val themeColor: (ThemeColor) -> Unit = {},
    val pureBlack: (Boolean) -> Unit = {},
    val diagnostics: (Boolean) -> Unit = {},
    val openDiagnostics: () -> Unit = {},
    val whatsNew: () -> Unit = {},
    val autoUpdates: (Boolean) -> Unit = {},
    val checkUpdates: () -> Unit = {},
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    versionName: String,
    updates: UpdatesUi?,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        ScreenTitle(stringResource(R.string.nav_settings))

        ListHeader(stringResource(R.string.settings_appearance))
        SettingsGroup {
            SettingLabel(stringResource(R.string.settings_theme))
            ConnectedChoice(
                options = ThemeMode.entries,
                selected = state.themeMode,
                onSelect = actions.themeMode,
                label = { stringResource(it.label) },
                modifier = Modifier.padding(bottom = 16.dp),
            )
            SettingsDivider()
            SettingLabel(stringResource(R.string.settings_color))
            ColorSwatches(state.themeColor, actions.themeColor)
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_pure_black),
                stringResource(R.string.settings_pure_black_detail),
                state.pureBlack,
                actions.pureBlack,
            )
        }

        ListHeader(stringResource(R.string.settings_routes))
        SettingsGroup {
            SettingLabel(stringResource(R.string.settings_walking_pace))
            ConnectedChoice(
                options = WalkingPace.entries,
                selected = state.plan.pace,
                onSelect = actions.walkingPace,
                label = { stringResource(R.string.pace_button, stringResource(it.label), kmh(it)) },
            )
            SettingDetail(stringResource(R.string.pace_detail, state.plan.pace.minutesPerKm, kmh(state.plan.pace)))
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_accessible),
                stringResource(R.string.settings_accessible_detail),
                state.plan.accessible,
                actions.accessible,
            )
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_bike_lanes),
                stringResource(R.string.settings_bike_lanes_detail),
                state.plan.preferBikeLanes,
                actions.preferBikeLanes,
            )
        }

        ListHeader(stringResource(R.string.settings_navigation))
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.settings_smart_bizi),
                stringResource(R.string.settings_smart_bizi_detail),
                state.smartBizi,
                actions.smartBizi,
            )
            SettingsDivider()
            SettingLabel(stringResource(R.string.settings_bizi_pass))
            ConnectedChoice(
                options = BiziPass.entries,
                selected = state.biziPass,
                onSelect = actions.biziPass,
                label = { stringResource(it.label) },
            )
            SettingDetail(stringResource(state.biziPass.detail))
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_keep_screen),
                stringResource(R.string.settings_keep_screen_detail),
                state.keepScreenOn,
                actions.keepScreenOn,
            )
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_hide_tabs),
                stringResource(R.string.settings_hide_tabs_detail),
                state.hideTabs,
                actions.hideTabs,
            )
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_nav_3d),
                stringResource(R.string.settings_nav_3d_detail),
                state.tilt3d,
                actions.tilt3d,
            )
        }

        ListHeader(stringResource(R.string.settings_map))
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.settings_places_as_buttons),
                stringResource(R.string.settings_places_as_buttons_detail),
                state.placesAsButtons,
                actions.placesAsButtons,
            )
            SettingsDivider()
            SwitchRow(
                stringResource(R.string.settings_pois),
                stringResource(R.string.settings_pois_detail),
                state.showPois,
                actions.showPois,
            )
        }

        ListHeader(stringResource(R.string.settings_advanced))
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.settings_diagnostics),
                stringResource(R.string.settings_diagnostics_detail),
                state.diagnostics,
                actions.diagnostics,
            )
            if (state.diagnostics) {
                FilledTonalButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = actions.openDiagnostics,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                ) { Text(stringResource(R.string.settings_diagnostics_open)) }
            }
        }

        ListHeader(stringResource(R.string.settings_about))
        SettingsGroup {
            Text(
                stringResource(R.string.settings_sources),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
            )
            val uri = LocalUriHandler.current
            TextButton(
                shapes = ButtonDefaults.shapes(),
                onClick = { uri.openUri(TRANSITOUS_SOURCES_URL) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.settings_sources_link)) }
            Text(
                stringResource(R.string.settings_version, versionName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = actions.whatsNew)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            )
            if (updates != null) {
                SettingsDivider()
                SwitchRow(
                    stringResource(R.string.settings_updates_title),
                    stringResource(R.string.settings_updates_summary),
                    state.autoUpdates,
                    actions.autoUpdates,
                )
                Button(
                    shapes = ButtonDefaults.shapes(),
                    onClick = actions.checkUpdates,
                    enabled = !updates.checking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                ) {
                    Text(
                        updates.availableVersion?.let { stringResource(R.string.settings_updates_available, it) }
                            ?: stringResource(R.string.settings_updates_check),
                    )
                }
            }
        }
    }
}

/**
 * Muestras redondas, todas a la vista, con su nombre debajo. La elegida lleva un aro y
 * una marca. "Fondo de pantalla" solo sale con colores dinámicos (Android 12+).
 */
@Composable
private fun ColorSwatches(selected: ThemeColor, onSelect: (ThemeColor) -> Unit) {
    val colors = ThemeColor.entries.filter { it != ThemeColor.WALLPAPER || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
        colors.chunked(COLORS_PER_ROW).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { color ->
                    val name = stringResource(color.label)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(role = Role.RadioButton) { if (color != selected) onSelect(color) }
                            .padding(top = 6.dp, bottom = 10.dp)
                            .clearAndSetSemantics {
                                contentDescription = name
                                role = Role.RadioButton
                                this.selected = color == selected
                            },
                    ) {
                        Swatch(color, color == selected)
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                repeat(COLORS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Swatch(color: ThemeColor, on: Boolean) {
    val fill = if (color == ThemeColor.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Los tres acentos del fondo de pantalla, en rueda: "los colores del sistema".
        val a1 = colorResource(android.R.color.system_accent1_400)
        Brush.sweepGradient(listOf(a1, colorResource(android.R.color.system_accent2_400), colorResource(android.R.color.system_accent3_400), a1))
    } else {
        Brush.linearGradient(listOf(Color(color.seed), Color(color.seed)))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(52.dp)
            .then(if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape).padding(5.dp) else Modifier.padding(0.dp)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(fill, CircleShape),
        ) {
            if (on) Icon(painterResource(DR.drawable.ic_check), contentDescription = null, tint = Color.White)
        }
    }
}

private fun kmh(pace: WalkingPace): String = String.format(Locale.forLanguageTag("es"), "%.1f", pace.kmPerHour)

private val WalkingPace.label: Int
    get() = when (this) {
        WalkingPace.SLOW -> R.string.pace_slow
        WalkingPace.NORMAL -> R.string.pace_normal
        WalkingPace.BRISK -> R.string.pace_brisk
    }

private val BiziPass.label: Int
    get() = when (this) {
        BiziPass.YEAR_OR_MONTH -> R.string.bizi_pass_year
        BiziPass.DAY -> R.string.bizi_pass_day
        BiziPass.SINGLE -> R.string.bizi_pass_single
    }

private val BiziPass.detail: Int
    get() = when (this) {
        BiziPass.YEAR_OR_MONTH -> R.string.bizi_pass_detail_year
        BiziPass.DAY -> R.string.bizi_pass_detail_day
        BiziPass.SINGLE -> R.string.bizi_pass_detail_single
    }

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.theme_system_short
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }

private const val COLORS_PER_ROW = 4

/** Las fuentes de datos de Transitous (qué operadores usa para las rutas). */
const val TRANSITOUS_SOURCES_URL = "https://transitous.org/sources/"

@Preview
@Composable
private fun SettingsPreview() {
    ZazaMovingTheme {
        SettingsScreen(SettingsUiState(), "1.0.6", UpdatesUi(null, false), SettingsActions())
    }
}
