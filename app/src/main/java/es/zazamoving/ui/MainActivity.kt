package es.zazamoving.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.applyChosenColor
import es.zazamoving.core.alerts.Alerts
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.transport.Freshness
import es.zazamoving.data.UpdateState
import es.zazamoving.databinding.ActivityMainBinding
import es.zazamoving.navigation.NavigationStatus
import es.zazamoving.ui.alerts.AlertsFragment
import es.zazamoving.ui.common.UpdateSheet
import es.zazamoving.ui.common.WhatsNew
import es.zazamoving.ui.favourites.FavouritesFragment
import es.zazamoving.ui.journey.JourneyFragment
import es.zazamoving.ui.map.MapFragment
import es.zazamoving.ui.places.PlaceImporter
import es.zazamoving.ui.places.PlacePoint
import es.zazamoving.ui.places.PlaceSearchFragment
import es.zazamoving.ui.settings.SettingsFragment
import es.zazamoving.ui.stops.StopListFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Una sola actividad con cinco pestañas (mapa, cerca/buscar, favoritos, avisos, ajustes). Los
 * fragmentos se crean una vez y se muestran/ocultan, así el mapa no se
 * recarga al cambiar de pestaña.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) viewModel.startLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyChosenColor()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.bottomNavigation.updatePadding(bottom = bars.bottom)
            systemBottomInset = bars.bottom
            applyTabsHidden(tabsHidden)
            // Las pantallas superpuestas tapan la barra de pestañas: su hueco es el teclado o la barra del sistema.
            binding.overlayHost.updatePadding(bottom = maxOf(bars.bottom, ime.bottom))
            insets
        }

        if (savedInstanceState == null) {
            supportFragmentManager.commit {
                add(R.id.fragment_host, MapFragment(), TAG_MAP)
                add(R.id.fragment_host, StopListFragment(), TAG_LIST)
                add(R.id.fragment_host, FavouritesFragment(), TAG_FAVOURITES)
                add(R.id.fragment_host, AlertsFragment(), TAG_ALERTS)
                add(R.id.fragment_host, SettingsFragment(), TAG_SETTINGS)
            }
            supportFragmentManager.executePendingTransactions()
            showTab(R.id.nav_map)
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

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            // Sobre la pantalla de bloqueo, el resto de la app no se abre.
            if (_lockScreen.value && item.itemId != R.id.nav_map) return@setOnItemSelectedListener false
            showTab(item.itemId)
            true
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
                if (journey?.navigating != true) endDialog?.dismiss()
            }
        }

        // Navegando, la barra de pestañas se oculta (si así está en ajustes): más mapa a la vista.
        // En la pantalla de bloqueo, siempre: sólo se ve la ruta.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.shownJourney, viewModel.navHideTabs, lockScreen) { journey, hide, locked -> locked || hide && journey?.navigating == true }
                    .collect { hidden ->
                        if (hidden != tabsHidden) TransitionManager.beginDelayedTransition(binding.tabsRoot, AutoTransition().setDuration(200))
                        applyTabsHidden(hidden)
                    }
            }
        }

        // Marca de avisos nuevos en la pestaña; con la pestaña abierta, se dan por vistos.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(appContainer.alertsRepository.state, appContainer.preferences.seenAlerts, currentTab) { alerts, seen, tab ->
                    val now = System.currentTimeMillis()
                    val notify = Alerts.worthNotifying(Alerts.active(alerts.snapshot, now), now).map { it.id }.toSet()
                    Triple(notify, seen, tab)
                }.collect { (notify, seen, tab) ->
                    if (tab == R.id.nav_alerts) {
                        if (notify != seen && notify.isNotEmpty()) appContainer.preferences.setSeenAlerts(notify)
                        binding.bottomNavigation.removeBadge(R.id.nav_alerts)
                    } else {
                        val unseen = (notify - seen).size
                        if (unseen == 0) {
                            binding.bottomNavigation.removeBadge(R.id.nav_alerts)
                        } else {
                            binding.bottomNavigation.getOrCreateBadge(R.id.nav_alerts).apply {
                                number = unseen
                                setContentDescriptionQuantityStringsResource(R.plurals.alerts_new_badge)
                            }
                        }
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
            supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
            if (binding.bottomNavigation.selectedItemId != R.id.nav_map) binding.bottomNavigation.selectedItemId = R.id.nav_map
        }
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

    private var endDialog: androidx.appcompat.app.AlertDialog? = null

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
            if (endDialog?.isShowing == true) return@launch
            val onBike = viewModel.navOnboard.value?.mode == es.zazamoving.core.journey.LegMode.BIZI
            endDialog = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.nav_end_title)
                .setMessage(if (onBike) R.string.nav_end_message_bike else R.string.nav_end_message)
                .setNegativeButton(R.string.nav_end_keep, null)
                .setPositiveButton(R.string.nav_stop) { _, _ -> viewModel.stopNavigation() }
                .show()
        }
    }

    /** "Terminar" en la notificación abre la app en el mapa y pregunta. */
    private fun endNavigationFrom(intent: Intent) {
        if (intent.action != ACTION_END_NAVIGATION) return
        intent.action = null
        if (binding.bottomNavigation.selectedItemId != R.id.nav_map) binding.bottomNavigation.selectedItemId = R.id.nav_map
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
                supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
                binding.bottomNavigation.selectedItemId != R.id.nav_map -> binding.bottomNavigation.selectedItemId = R.id.nav_map
                else -> {
                    if (!_lockScreen.value) Toast.makeText(this@MainActivity, R.string.nav_keeps_going, Toast.LENGTH_SHORT).show()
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

    private var tabsHidden = false
    private var systemBottomInset = 0

    /** Sin la barra de pestañas, el hueco de la barra del sistema lo pone el contenido. */
    private fun applyTabsHidden(hidden: Boolean) {
        tabsHidden = hidden
        binding.bottomNavigation.isVisible = !hidden
        binding.fragmentHost.updatePadding(bottom = if (hidden) systemBottomInset else 0)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        currentTab.value = binding.bottomNavigation.selectedItemId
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
                supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
                binding.bottomNavigation.selectedItemId = R.id.nav_favourites
                val count = plan.places.size
                Snackbar.make(binding.root, resources.getQuantityString(R.plurals.import_done, count, count), Snackbar.LENGTH_LONG)
                    .setAnchorView(binding.bottomNavigation)
                    .setAction(R.string.undo) { viewModel.undoImport(plan) }
                    .show()
            }
        }
    }

    /** Desde el widget: abre el mapa en la parada (una vez; al recrear la actividad no se repite). */
    private fun openStopFrom(intent: Intent) {
        val key = intent.getStringExtra(EXTRA_STOP) ?: return
        intent.removeExtra(EXTRA_STOP)
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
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
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        binding.bottomNavigation.selectedItemId = R.id.nav_map
        Toast.makeText(this, R.string.shared_opening, Toast.LENGTH_SHORT).show()
        viewModel.openShared(text, getString(R.string.shared_place)) { found ->
            if (!found) Toast.makeText(this, R.string.shared_not_found, Toast.LENGTH_LONG).show()
        }
    }

    /** Para que la lista o favoritos puedan llevar al mapa centrado en una parada. */
    fun showOnMap(stopKey: String) {
        binding.bottomNavigation.selectedItemId = R.id.nav_map
        (supportFragmentManager.findFragmentByTag(TAG_MAP) as? MapFragment)?.focusStop(stopKey)
    }

    /** Abre el buscador de sitios; el resultado llega por setFragmentResult con [requestKey]. */
    fun openPlaceSearch(requestKey: String, hint: String, allowMyLocation: Boolean) {
        supportFragmentManager.commit {
            setReorderingAllowed(true)
            setCustomAnimations(R.anim.overlay_enter, 0, 0, R.anim.overlay_exit)
            add(R.id.overlay_host, PlaceSearchFragment.newInstance(requestKey, hint, allowMyLocation))
            addToBackStack(null)
        }
    }

    /** Abre el planificador. Sin [from], sale de "mi ubicación". */
    fun openJourney(from: PlacePoint? = null, to: PlacePoint?) {
        supportFragmentManager.commit {
            setReorderingAllowed(true)
            setCustomAnimations(R.anim.overlay_enter, 0, 0, R.anim.overlay_exit)
            add(R.id.overlay_host, JourneyFragment.newInstance(from, to))
            addToBackStack(null)
        }
    }

    /** Cierra buscador y planificador y deja el mapa delante (donde se dibuja la ruta elegida). */
    fun showMapOverlaysClosed() {
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        binding.bottomNavigation.selectedItemId = R.id.nav_map
    }

    /** Desde la ficha de una parada: abre la pestaña de avisos. */
    fun showAlerts() {
        binding.bottomNavigation.selectedItemId = R.id.nav_alerts
    }

    /** Desde la ficha de un poste: el recorrido de una línea, dibujado en el mapa. */
    fun showLine(line: String) {
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        binding.bottomNavigation.selectedItemId = R.id.nav_map
        viewModel.showLine(line)
    }

    /** Desde ajustes: abre el mapa encuadrado en una ubicación guardada. */
    fun showPlaceOnMap(place: SavedPlace) {
        binding.bottomNavigation.selectedItemId = R.id.nav_map
        (supportFragmentManager.findFragmentByTag(TAG_MAP) as? MapFragment)?.focusPlace(place)
    }

    /** Pestaña a la vista, para saber si los avisos se están viendo. */
    private val currentTab = MutableStateFlow(R.id.nav_map)

    private fun showTab(itemId: Int) {
        currentTab.value = itemId
        val target = when (itemId) {
            R.id.nav_list -> TAG_LIST
            R.id.nav_favourites -> TAG_FAVOURITES
            R.id.nav_alerts -> TAG_ALERTS
            R.id.nav_settings -> TAG_SETTINGS
            else -> TAG_MAP
        }
        supportFragmentManager.commit {
            // Fundido corto entre pestañas.
            setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
            listOf(TAG_MAP, TAG_LIST, TAG_FAVOURITES, TAG_ALERTS, TAG_SETTINGS).forEach { tag ->
                val fragment: Fragment = supportFragmentManager.findFragmentByTag(tag) ?: return@forEach
                if (tag == target) show(fragment) else hide(fragment)
            }
        }
    }

    companion object {
        /** Parada que abrir (StopKey codificada), desde el widget. */
        const val EXTRA_STOP = "es.zazamoving.STOP"

        /** Desde el "Terminar" de la notificación de navegación. */
        const val ACTION_END_NAVIGATION = "es.zazamoving.END_NAVIGATION"
        private const val RESTORE_WAIT_MILLIS = 3_000L

        private const val TAG_MAP = "map"
        private const val TAG_LIST = "list"
        private const val TAG_FAVOURITES = "favourites"
        private const val TAG_ALERTS = "alerts"
        private const val TRAM_BOARD_MILLIS = 30_000L
        private const val TAG_SETTINGS = "settings"
    }
}
