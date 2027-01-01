package es.zazamoving.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.Outcome
import es.zazamoving.core.common.AppInfo
import es.zazamoving.core.journey.PlanOptions
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.settings.ThemeColor
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.core.update.AppRelease
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.AppUpdater
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val plan: PlanOptions = PlanOptions(),
    val smartBizi: Boolean = true,
    val biziPass: BiziPass = BiziPass.YEAR_OR_MONTH,
    val keepScreenOn: Boolean = true,
    val hideTabs: Boolean = true,
    val tilt3d: Boolean = false,
    val placesAsButtons: Boolean = false,
    val showPois: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeColor: ThemeColor = ThemeColor.WALLPAPER,
    val pureBlack: Boolean = false,
    val diagnostics: Boolean = false,
    val autoUpdates: Boolean = true,
)

/** Cómo fue "Buscar ahora". */
sealed interface UpdateCheck {
    data object Idle : UpdateCheck
    data object Checking : UpdateCheck
    data object UpToDate : UpdateCheck
    data object Failed : UpdateCheck
    data class Found(val release: AppRelease) : UpdateCheck
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: AppPreferences,
    private val updater: AppUpdater,
    info: AppInfo,
) : ViewModel() {

    val versionName: String = info.versionName

    /** Solo las versiones de GitHub se actualizan solas. */
    val updatesEnabled: Boolean = updater.enabled

    val available: StateFlow<AppRelease?> = updater.available

    val state: StateFlow<SettingsUiState> = combine(
        combine(preferences.planOptions, preferences.smartBiziStations, preferences.biziPass, ::Triple),
        combine(preferences.navKeepScreenOn, preferences.navHideTabs, preferences.navTilt3d, ::Triple),
        combine(preferences.placesAsButtons, preferences.showPois, ::Pair),
        combine(preferences.themeMode, preferences.themeColor, preferences.pureBlack, ::Triple),
        combine(preferences.connectionDiagnostics, preferences.autoUpdates, ::Pair),
    ) { (plan, smart, pass), (screen, tabs, tilt), (buttons, pois), (mode, color, black), (diagnostics, auto) ->
        SettingsUiState(plan, smart, pass, screen, tabs, tilt, buttons, pois, mode, color, black, diagnostics, auto)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private val _updateCheck = MutableStateFlow<UpdateCheck>(UpdateCheck.Idle)
    val updateCheck: StateFlow<UpdateCheck> = _updateCheck

    private fun save(change: suspend AppPreferences.() -> Unit) {
        viewModelScope.launch { preferences.change() }
    }

    fun setWalkingPace(pace: WalkingPace) = save { setWalkingPace(pace) }
    fun setAccessible(value: Boolean) = save { setAccessibleRoutes(value) }
    fun setPreferBikeLanes(value: Boolean) = save { setPreferBikeLanes(value) }
    fun setSmartBizi(value: Boolean) = save { setSmartBiziStations(value) }
    fun setBiziPass(pass: BiziPass) = save { setBiziPass(pass) }
    fun setKeepScreenOn(value: Boolean) = save { setNavKeepScreenOn(value) }
    fun setHideTabs(value: Boolean) = save { setNavHideTabs(value) }
    fun setTilt3d(value: Boolean) = save { setNavTilt3d(value) }
    fun setPlacesAsButtons(value: Boolean) = save { setPlacesAsButtons(value) }
    fun setShowPois(value: Boolean) = save { setShowPois(value) }
    fun setThemeMode(mode: ThemeMode) = save { setThemeMode(mode) }
    fun setThemeColor(color: ThemeColor) = save { setThemeColor(color) }
    fun setPureBlack(value: Boolean) = save { setPureBlack(value) }
    fun setDiagnostics(value: Boolean) = save { setConnectionDiagnostics(value) }
    fun setAutoUpdates(value: Boolean) = save { setAutoUpdates(value) }

    fun checkForUpdates() {
        if (_updateCheck.value == UpdateCheck.Checking) return
        _updateCheck.value = UpdateCheck.Checking
        viewModelScope.launch {
            val outcome = updater.check()
            val found = (outcome as? Outcome.Success)?.value
            _updateCheck.value = when {
                found != null -> UpdateCheck.Found(found)
                outcome is Outcome.Success -> UpdateCheck.UpToDate
                else -> UpdateCheck.Failed
            }
        }
    }

    fun onUpdateCheckShown() {
        _updateCheck.value = UpdateCheck.Idle
    }
}
