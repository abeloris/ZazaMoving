package es.zazamoving.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.appContainer
import es.zazamoving.applyTheme
import es.zazamoving.core.alerts.Alerts
import es.zazamoving.core.designsystem.component.ConfirmDialog
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.core.transport.Freshness
import es.zazamoving.core.transport.StopKey
import es.zazamoving.data.UpdateState
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.navigation.NavigationStatus
import es.zazamoving.nightUiMode
import es.zazamoving.ui.common.AppOverlays
import es.zazamoving.ui.common.HasOverlays
import es.zazamoving.ui.common.UpdateSheet
import es.zazamoving.ui.common.WhatsNew
import es.zazamoving.ui.common.isNightMode
import es.zazamoving.ui.common.showComposeDialog
import es.zazamoving.ui.map.MapController
import es.zazamoving.ui.places.PlaceImporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import es.zazamoving.core.ui.R as UiR

/**
 * Una sola actividad con la app en Compose ([ZazaApp]): cinco pestañas (mapa, cerca,
 * favoritos, avisos, ajustes) con el mapa siempre debajo, así no se recarga al cambiar.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity(), HasOverlays {

    val viewModel: MainViewModel by viewModels()
    private lateinit var state: AppState
    private lateinit var map: MapController
    override val overlays = AppOverlays()
    private val tabsHidden = MutableStateFlow(false)
    private val alertsBadge = MutableStateFlow(0)

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) viewModel.startLocation()
    }

    // El modo claro u oscuro elegido en ajustes. En Android 12+ lo aplica el sistema
    // (UiModeManager, ver applyTheme); antes, esta actividad cambia su configuración.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val mode = (newBase.applicationContext as ZazaMovingApplication).startup.mode
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && mode != ThemeMode.SYSTEM) {
            applyOverrideConfiguration(Configuration().apply { uiMode = nightUiMode(newBase.resources.configuration.uiMode, mode) })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        state = AppState(savedInstanceState)
        map = MapController(this, viewModel, savedInstanceState)
        val startup = (application as ZazaMovingApplication).startup
        // Negro puro: también la ventana, para que no se vea otro fondo al abrir.
        if (startup.pureBlack && isNightMode) window.setBackgroundDrawable(Color.BLACK.toDrawable())
        setContent {
            ZazaMovingTheme(color = startup.color, pureBlack = startup.pureBlack) {
                val hidden by tabsHidden.collectAsStateWithLifecycle()
                val badge by alertsBadge.collectAsStateWithLifecycle()
                ZazaApp(this, state, map, hidden, badge)
            }
        }

        openStopFrom(intent)
        if (savedInstanceState == null && !importFrom(intent)) openSharedFrom(intent)
        endNavigationFrom(intent)
        onBackPressedDispatcher.addCallback(this, navigatingBack)
        // Tras actualizar, una vez: las novedades. Si no, una vez al día, si hay versión nueva.
        // Nunca sobre la pantalla de bloqueo ni interrumpiendo una navegación.
        if (savedInstanceState == null) {
            lifecycleScope.launch {
                if (_lockScreen.value || WhatsNew.showIfUpdated(this@MainActivity, appContainer.preferences)) return@launch
                val release = appContainer.updater.checkIfDue() ?: return@launch
                if (_lockScreen.value || viewModel.shownJourney.value?.navigating == true || isFinishing || isDestroyed) return@launch
                UpdateSheet.show(this@MainActivity, release, appContainer.updater)
            }
        }

        // Refresco periódico mientras la app está en pantalla. Los avisos van
        // por su cuenta: cada fuente sólo se pide cuando le toca.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (appContainer.deviceLocation.hasPermission()) viewModel.startLocation()
                while (true) {
                    viewModel.refresh()
                    appContainer.alertsRepository.refreshInBackground()
                    delay(Freshness.LIVE_MILLIS)
                }
            }
        }

        // Minutos del tranvía en el mapa y las listas: una lectura de todas las paradas cada 30 s
        // (el tranvía los recalcula cada minuto; así nunca llevan más de medio minuto de retraso).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    appContainer.arrivalsRepository.refreshTramBoard()
                    delay(TRAM_BOARD_MILLIS)
                }
            }
        }

        // Navegando, la app se puede ver sobre la pantalla de bloqueo (sólo la ruta, ver [lockScreen]).
        lifecycleScope.launch {
            viewModel.shownJourney.collect { journey ->
                setShownOverLockScreen(journey?.navigating == true)
                updateLockScreen()
                navigatingBack.isEnabled = journey?.navigating == true
                if (journey?.navigating != true) {
                    endDialog?.invoke()
                    endDialog = null
                }
            }
        }

        // Navegando, la barra de pestañas se oculta (si así está en ajustes): más mapa a la vista.
        // En la pantalla de bloqueo, siempre: sólo se ve la ruta.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.shownJourney, viewModel.navHideTabs, lockScreen) { journey, hide, locked -> locked || hide && journey?.navigating == true }
                    .collect { tabsHidden.value = it }
            }
        }

        // Marca de avisos nuevos en la pestaña; con la pestaña abierta, se dan por vistos.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(appContainer.alertsRepository.state, appContainer.preferences.seenAlerts, snapshotFlow { state.tab }) { alerts, seen, tab ->
                    val now = System.currentTimeMillis()
                    val notify = Alerts.worthNotifying(Alerts.active(alerts.snapshot, now), now).map { it.id }.toSet()
                    Triple(notify, seen, tab)
                }.collect { (notify, seen, tab) ->
                    if (tab == AppTab.ALERTS) {
                        if (notify != seen && notify.isNotEmpty()) appContainer.preferences.setSeenAlerts(notify)
                        alertsBadge.value = 0
                    } else {
                        alertsBadge.value = (notify - seen).size
                    }
                }
            }
        }

        // Android pide confirmar la instalación de una versión nueva: su ventana, con la app a la vista.
        if (appContainer.updater.enabled) {
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    combine(appContainer.updater.state, lockScreen) { state, locked -> state.takeUnless { locked } }.collect { state ->
                        if (state !is UpdateState.Confirm) return@collect
                        val opened = runCatching { startActivity(state.intent) }.isSuccess
                        if (opened) appContainer.updater.confirmShown() else appContainer.updater.onInstallStatus(PackageInstaller.STATUS_FAILURE, null)
                    }
                }
            }
        }

        // Tema y color elegidos en ajustes: se aplican recreando la pantalla (el mapa carga su estilo).
        lifecycleScope.launch {
            val app = application as ZazaMovingApplication
            appContainer.preferences.themeMode.distinctUntilChanged().collect { mode ->
                if (mode == app.startup.mode) return@collect
                app.rememberThemeMode(mode)
                applyTheme(app, mode)
                // En Android 12+ el sistema ya recrea la pantalla si cambia el modo.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) recreate()
            }
        }
        lifecycleScope.launch {
            val app = application as ZazaMovingApplication
            appContainer.preferences.pureBlack.distinctUntilChanged().collect { black ->
                if (black == app.startup.pureBlack) return@collect
                app.rememberPureBlack(black)
                recreate()
            }
        }
        lifecycleScope.launch {
            val app = application as ZazaMovingApplication
            appContainer.preferences.themeColor.distinctUntilChanged().collect { color ->
                if (color == app.startup.color) return@collect
                // El icono de la app, a juego, se cambia al salir de ella (ver ZazaMovingApplication.IconWhenHidden).
                app.rememberThemeColor(color)
                recreate()
            }
        }

        if (savedInstanceState == null && !appContainer.deviceLocation.hasPermission()) {
            requestLocation()
        }
    }

    // --- Pantalla de bloqueo ---

    private val _lockScreen = MutableStateFlow(false)

    /**
     * La app se está viendo sobre la pantalla de bloqueo (navegando, sin
     * desbloquear). Entonces sólo se enseña la ruta: ni pestañas, ni buscador,
     * ni sitios guardados; terminar la ruta o tocar otra cosa pide desbloquear.
     */
    val lockScreen: StateFlow<Boolean> = _lockScreen.asStateFlow()

    private fun setShownOverLockScreen(show: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(show)
        } else {
            @Suppress("DEPRECATION")
            if (show) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED) else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    private fun updateLockScreen() {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked && viewModel.shownJourney.value?.navigating == true
        if (locked == _lockScreen.value) return
        _lockScreen.value = locked
        if (locked) {
            // Lo que estuviera abierto (buscador, planificador, otra pestaña) se cierra: sólo la ruta.
            state.showMap()
            state.connectionOpen = false
        }
        state.locked = locked
    }

    /** Pide desbloquear el móvil y, si se hace, sigue con [action]. */
    fun requestUnlock(action: () -> Unit) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            updateLockScreen()
            action()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    updateLockScreen()
                    action()
                }
            },
        )
    }

    // --- Terminar la ruta ---

    /** Cierra la pregunta de "Terminar" si está abierta. */
    private var endDialog: (() -> Unit)? = null

    /**
     * Terminar la ruta nunca va de un solo toque (tarjeta o notificación):
     * se pregunta antes. Sobre la pantalla de bloqueo, desbloquear ya es la
     * confirmación (en el bolsillo no se desbloquea sin querer).
     */
    fun confirmEndNavigation() {
        lifecycleScope.launch {
            // Abierta desde la notificación con la app recién creada, el viaje tarda un momento en cargarse.
            withTimeoutOrNull(RESTORE_WAIT_MILLIS) { viewModel.shownJourney.first { it?.navigating == true } } ?: return@launch
            if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                requestUnlock { viewModel.stopNavigation() }
                return@launch
            }
            if (endDialog != null) return@launch
            val onBike = viewModel.navOnboard.value?.mode == LegMode.BIZI
            endDialog = showComposeDialog(onDismiss = { endDialog = null }) { dismiss ->
                ConfirmDialog(
                    title = stringResource(UiR.string.nav_end_title),
                    text = stringResource(if (onBike) UiR.string.nav_end_message_bike else UiR.string.nav_end_message),
                    confirm = stringResource(UiR.string.nav_stop),
                    dismiss = stringResource(UiR.string.nav_end_keep),
                    onConfirm = viewModel::stopNavigation,
                    onDismiss = dismiss,
                )
            }
        }
    }

    /** "Terminar" en la notificación abre la app en el mapa y pregunta. */
    private fun endNavigationFrom(intent: Intent) {
        if (intent.action != ACTION_END_NAVIGATION) return
        intent.action = null
        state.selectTab(AppTab.MAP)
        confirmEndNavigation()
    }

    /**
     * Navegando, "atrás" no cierra la app (se perdería el seguimiento): cierra
     * lo que haya abierto, vuelve al mapa y, desde el mapa, la manda al fondo.
     * La ruta sigue en la notificación.
     */
    private val navigatingBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                state.overlays.size > 1 -> state.back()
                state.tab != AppTab.MAP -> state.selectTab(AppTab.MAP)
                else -> {
                    if (!_lockScreen.value) Toast.makeText(this@MainActivity, UiR.string.nav_keeps_going, Toast.LENGTH_SHORT).show()
                    moveTaskToBack(true)
                }
            }
        }
    }

    /** Encender la pantalla o desbloquear cambia lo que se puede enseñar. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateLockScreen()
    }

    override fun onStart() {
        super.onStart()
        NavigationStatus.appVisible = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        updateLockScreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateLockScreen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        state.save(outState)
        map.onSaveInstanceState(outState)
    }

    @Deprecated("Sigue siendo lo que usa MapView")
    override fun onLowMemory() {
        @Suppress("DEPRECATION")
        super.onLowMemory()
        map.onLowMemory()
    }

    override fun onStop() {
        NavigationStatus.appVisible = false
        unregisterReceiver(screenReceiver)
        super.onStop()
        // Navegando, la posición sigue (para la notificación y la estación Bizi alternativa).
        if (!viewModel.keepsLocationInBackground) viewModel.stopLocation()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Para la notificación de navegación (Android 13+ la pide aparte). */
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestLocation() {
        if (appContainer.deviceLocation.hasPermission()) {
            viewModel.startLocation()
        } else {
            locationPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openStopFrom(intent)
        if (!importFrom(intent)) openSharedFrom(intent)
        endNavigationFrom(intent)
    }

    /**
     * Un fichero de ubicaciones (GPX, KML o KMZ) abierto o compartido desde
     * otra app, p. ej. al exportar una lista en CoMaps. true si lo era.
     */
    private fun importFrom(intent: Intent): Boolean {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" }
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return false
        // Una sola vez: al girar la pantalla no se vuelve a importar.
        intent.action = null
        importPlaces(uri)
        return true
    }

    /** Importa ubicaciones de [uri] (pregunta antes) y, si se guardan, enseña Favoritos. */
    fun importPlaces(uri: Uri) {
        lifecycleScope.launch {
            PlaceImporter.import(this@MainActivity, viewModel, uri) { plan ->
                state.closeOverlays()
                state.selectTab(AppTab.FAVOURITES)
                val count = plan.places.size
                lifecycleScope.launch {
                    val result = state.snackbar.showSnackbar(
                        resources.getQuantityString(UiR.plurals.import_done, count, count),
                        actionLabel = getString(UiR.string.undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoImport(plan)
                }
            }
        }
    }

    /** Desde el widget: abre el mapa en la parada (una vez; al recrear la actividad no se repite). */
    private fun openStopFrom(intent: Intent) {
        val key = intent.getStringExtra(EXTRA_STOP) ?: return
        intent.removeExtra(EXTRA_STOP)
        showOnMap(key)
    }

    /**
     * Una ubicación compartida desde otra app (un enlace de mapas, `geo:`,
     * coordenadas o una dirección): se marca en el mapa como un sitio buscado.
     */
    private fun openSharedFrom(intent: Intent) {
        val text = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
                .joinToString("\n").ifBlank { null }
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        // Una sola vez: al girar la pantalla no se vuelve a abrir.
        intent.action = null
        state.showMap()
        Toast.makeText(this, UiR.string.shared_opening, Toast.LENGTH_SHORT).show()
        viewModel.openShared(text, getString(UiR.string.shared_place)) { found ->
            if (!found) Toast.makeText(this, UiR.string.shared_not_found, Toast.LENGTH_LONG).show()
        }
    }

    /** Para que la lista o favoritos puedan llevar al mapa centrado en una parada. */
    fun showOnMap(stopKey: String) {
        state.showMap()
        map.focusStop(stopKey)
    }

    /** Abre el buscador de sitios; el sitio elegido va a quien lo pidió ([request]). */
    fun openPlaceSearch(request: PlaceRequest, hint: String, allowMyLocation: Boolean) {
        state.open(Overlay.Search(request, hint, allowMyLocation))
    }

    /** Abre el planificador. Sin [from], sale de "mi ubicación". */
    fun openJourney(from: PlacePoint? = null, to: PlacePoint?) {
        state.open(Overlay.Journey(from, to))
    }

    /** La ficha de una parada, en una hoja. */
    fun openStop(key: StopKey, fromMap: Boolean = false) {
        state.stopSheet = StopSheet(key.encode(), fromMap)
    }

    /** Diagnóstico de conexión, en una hoja. */
    fun openConnection() {
        state.connectionOpen = true
    }

    /** Desde la ficha de un poste: el recorrido de una línea, dibujado en el mapa. */
    fun showLine(line: String) {
        state.showMap()
        viewModel.showLine(line)
    }

    /** Desde Favoritos: abre el mapa encuadrado en una ubicación guardada. */
    fun showPlaceOnMap(place: SavedPlace) {
        state.showMap()
        map.focusPlace(place)
    }

    companion object {
        /** Parada que abrir (StopKey codificada), desde el widget. */
        const val EXTRA_STOP = "es.zazamoving.STOP"

        /** Desde el "Terminar" de la notificación de navegación. */
        const val ACTION_END_NAVIGATION = "es.zazamoving.END_NAVIGATION"
        private const val RESTORE_WAIT_MILLIS = 3_000L

        private const val TRAM_BOARD_MILLIS = 30_000L
    }
}
