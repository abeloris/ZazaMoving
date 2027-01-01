package es.zazamoving.ui

import android.os.Bundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import androidx.navigation3.runtime.result.ResultEventBus
import androidx.navigation3.ui.NavDisplay
import es.zazamoving.appContainer
import es.zazamoving.core.designsystem.component.TabBar
import es.zazamoving.core.designsystem.component.TabItem
import es.zazamoving.core.designsystem.component.tabBarColor
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.ui.Texts
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.feature.alerts.AlertsRoute
import es.zazamoving.feature.alerts.AlertsViewModel
import es.zazamoving.feature.journey.JourneyNavigation
import es.zazamoving.feature.journey.JourneyRoute
import es.zazamoving.feature.journey.JourneyViewModel
import es.zazamoving.feature.nearby.NearbyRoute
import es.zazamoving.feature.nearby.NearbyViewModel
import es.zazamoving.feature.search.PlaceSearchRoute
import es.zazamoving.feature.search.PlaceSearchViewModel
import es.zazamoving.feature.settings.ConnectionRoute
import es.zazamoving.feature.settings.SettingsRoute
import es.zazamoving.feature.stop.StopDetailNavigation
import es.zazamoving.feature.stop.StopDetailRoute
import es.zazamoving.feature.stop.StopDetailViewModel
import es.zazamoving.ui.common.AppOverlaysHost
import es.zazamoving.ui.common.UpdateSheet
import es.zazamoving.ui.common.WhatsNew
import es.zazamoving.ui.favourites.FavouritesTab
import es.zazamoving.ui.map.MapController
import kotlinx.coroutines.delay
import es.zazamoving.core.ui.R as UiR

/**
 * La app entera: el mapa siempre debajo (no se recarga al cambiar de pestaña), las otras
 * pestañas encima, la barra de pestañas abajo y, tapándolo todo, el buscador y el
 * planificador (Navigation 3). Las fichas y los diálogos van en hojas.
 */
@Composable
fun ZazaApp(activity: MainActivity, state: AppState, map: MapController, tabsHidden: Boolean, alertsBadge: Int) {
    val results = remember { ResultEventBus() }
    CompositionLocalProvider(LocalResultEventBus provides results) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Tabs(activity, state, map, tabsHidden, alertsBadge)
            Overlays(activity, state)
        }
        ResultEffect<PlacePoint>(PlaceRequest.MAP.name, results) { map.onSearchResult(it) }
        StopSheetHost(activity, state)
        ConnectionSheetHost(state)
        AppOverlaysHost(activity.overlays)
    }
}

@Composable
private fun Tabs(activity: MainActivity, state: AppState, map: MapController, tabsHidden: Boolean, alertsBadge: Int) {
    val saveable = rememberSaveableStateHolder()
    // El mapa deja de verse (y la brújula de leerse) cuando otra pestaña ya lo tapa.
    LaunchedEffect(state.tab) {
        if (state.tab == AppTab.MAP) {
            map.setVisible(true)
        } else {
            delay(TAB_FADE_MS.toLong())
            map.setVisible(false)
        }
    }
    Column(Modifier.fillMaxSize()) {
        // Sin la barra de pestañas, el hueco de la barra del sistema lo pone el contenido.
        val bottom = if (tabsHidden) Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else Modifier
        Box(Modifier.weight(1f).fillMaxWidth().then(bottom)) {
            map.Content()
            Crossfade(state.tab, animationSpec = tween(TAB_FADE_MS), label = "tab") { tab ->
                if (tab != AppTab.MAP) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                        saveable.SaveableStateProvider(tab.name) { TabScreen(activity, state, tab) }
                    }
                }
            }
            SnackbarHost(state.snackbar, Modifier.align(Alignment.BottomCenter))
        }
        AnimatedVisibility(!tabsHidden, enter = expandVertically(), exit = shrinkVertically()) {
            AppTabBar(state.tab, alertsBadge, state::selectTab)
        }
    }
}

/** La barra de pestañas, con la marca de avisos nuevos; su fondo llega bajo la barra del sistema. */
@Composable
fun AppTabBar(selected: AppTab, alertsBadge: Int, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, color = tabBarColor()) {
        val items = AppTab.entries.map { tab ->
            val badge = if (tab == AppTab.ALERTS) alertsBadge else 0
            TabItem(
                label = stringResource(tab.label),
                icon = tab.icon,
                selectedIcon = tab.selectedIcon,
                badge = badge,
                badgeDescription = if (badge > 0) pluralStringResource(UiR.plurals.alerts_new_badge, badge, badge) else "",
            )
        }
        TabBar(
            items,
            selected.ordinal,
            onSelect = { onSelect(AppTab.entries[it]) },
            Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
        )
    }
}

@Composable
private fun TabScreen(activity: MainActivity, state: AppState, tab: AppTab) {
    val openStop = { key: StopKey -> state.stopSheet = StopSheet(key.encode(), fromMap = false) }
    when (tab) {
        AppTab.MAP -> Unit
        AppTab.NEARBY -> {
            val viewModel: NearbyViewModel = hiltViewModel()
            Visible(viewModel::setVisible)
            NearbyRoute(viewModel, onOpenStop = openStop)
        }
        AppTab.FAVOURITES -> FavouritesTab(activity, state)
        AppTab.ALERTS -> {
            val viewModel: AlertsViewModel = hiltViewModel()
            Visible(viewModel::setVisible)
            AlertsRoute(viewModel)
        }
        AppTab.SETTINGS -> SettingsRoute(
            onOpenDiagnostics = { state.connectionOpen = true },
            onShowWhatsNew = { WhatsNew.show(activity) },
            onShowUpdate = { release -> UpdateSheet.show(activity, release, activity.appContainer.updater) },
        )
    }
}

/** Avisa a [setVisible] mientras la pestaña está a la vista (las listas solo se calculan entonces). */
@Composable
fun Visible(setVisible: (Boolean) -> Unit) {
    DisposableEffect(setVisible) {
        setVisible(true)
        onDispose { setVisible(false) }
    }
}

/** Buscador y planificador, encima de las pestañas: suben un poco y aparecen. */
@Composable
private fun Overlays(activity: MainActivity, state: AppState) {
    NavDisplay(
        backStack = state.overlays,
        // Las pantallas superpuestas tapan la barra de pestañas: su hueco es el teclado o la barra del sistema.
        modifier = Modifier.fillMaxSize(),
        onBack = { state.back() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        transitionSpec = { overlayEnter() togetherWith fadeOut(tween(OVERLAY_MS)) },
        popTransitionSpec = { fadeIn(tween(OVERLAY_MS)) togetherWith overlayExit() },
        predictivePopTransitionSpec = { fadeIn(tween(OVERLAY_MS)) togetherWith overlayExit() },
        entryProvider = { overlay ->
            NavEntry(overlay) {
                when (overlay) {
                    Overlay.Closed -> Unit
                    is Overlay.Search -> OverlaySurface { SearchOverlay(state, overlay) }
                    is Overlay.Journey -> OverlaySurface { JourneyOverlay(activity, state, overlay) }
                }
            }
        },
    )
}

private const val OVERLAY_MS = 250
private const val TAB_FADE_MS = 150

private fun overlayEnter() = slideInVertically(tween(OVERLAY_MS)) { it / 16 } + fadeIn(tween(OVERLAY_MS))

private fun overlayExit() = slideOutVertically(tween(OVERLAY_MS)) { it / 16 } + fadeOut(tween(OVERLAY_MS))

@Composable
private fun OverlaySurface(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)),
        color = MaterialTheme.colorScheme.surface,
    ) { content() }
}

@Composable
private fun SearchOverlay(state: AppState, overlay: Overlay.Search) {
    val results = LocalResultEventBus.current
    val viewModel: PlaceSearchViewModel = scopedViewModel(Bundle().apply { putBoolean(PlaceSearchViewModel.ARG_MY_LOCATION, overlay.allowMyLocation) })
    PlaceSearchRoute(
        viewModel,
        overlay.hint,
        onBack = state::back,
        onChoose = { point ->
            state.back()
            results.sendResult(overlay.request.name, point)
        },
    )
}

@Composable
private fun JourneyOverlay(activity: MainActivity, state: AppState, overlay: Overlay.Journey) {
    val args = Bundle().apply {
        putBundle(JourneyViewModel.ARG_FROM, overlay.from?.toBundle())
        putBundle(JourneyViewModel.ARG_TO, overlay.to?.toBundle())
    }
    val viewModel: JourneyViewModel = scopedViewModel(args)
    val results = LocalResultEventBus.current
    ResultEffect<PlacePoint>(PlaceRequest.JOURNEY_FROM.name, results) { viewModel.setFrom(it) }
    ResultEffect<PlacePoint>(PlaceRequest.JOURNEY_TO.name, results) { viewModel.setTo(it) }
    LaunchedEffect(Unit) { if (activity.viewModel.currentLocation == null) activity.requestLocation() }
    val context = LocalContext.current
    JourneyRoute(
        viewModel,
        JourneyNavigation(
            back = state::back,
            pickFrom = { state.open(Overlay.Search(PlaceRequest.JOURNEY_FROM, context.getString(UiR.string.search_origin_hint), allowMyLocation = true)) },
            pickTo = { state.open(Overlay.Search(PlaceRequest.JOURNEY_TO, context.getString(UiR.string.search_destination_hint), allowMyLocation = true)) },
            showOnMap = { journey, destination ->
                activity.viewModel.showJourney(journey, destination)
                state.showMap()
            },
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StopSheetHost(activity: MainActivity, state: AppState) {
    val sheet = state.stopSheet ?: return
    key(sheet) {
        val viewModel: StopDetailViewModel = scopedViewModel(Bundle().apply { putString(StopDetailViewModel.ARG_KEY, sheet.key) })
        val context = LocalContext.current
        ModalBottomSheet(
            onDismissRequest = { state.stopSheet = null },
            sheetState = rememberModalBottomSheetState(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            dragHandle = null,
        ) {
            // Cierra la ficha y luego va a otra pantalla.
            fun leave(then: () -> Unit) {
                state.stopSheet = null
                then()
            }
            StopDetailRoute(
                viewModel,
                StopDetailNavigation(
                    showOnMap = if (sheet.fromMap) null else ({ leave { activity.showOnMap(sheet.key) } }),
                    directions = { stop -> leave { activity.openJourney(to = PlacePoint(stop.name, Texts.summary(context, stop), stop.position)) } },
                    showLine = { line -> leave { activity.showLine(line) } },
                    showAlerts = { leave { state.selectTab(AppTab.ALERTS) } },
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionSheetHost(state: AppState) {
    if (!state.connectionOpen) return
    ModalBottomSheet(
        onDismissRequest = { state.connectionOpen = false },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
    ) { ConnectionRoute(scopedViewModel()) }
}

/**
 * Un ViewModel de Hilt que vive lo que vive quien lo pide (una hoja, una pantalla encima),
 * con [args] en su `SavedStateHandle`.
 */
@Composable
inline fun <reified VM : ViewModel> scopedViewModel(args: Bundle = Bundle.EMPTY): VM =
    hiltViewModel<VM>(rememberViewModelStoreOwner(defaultArgs = args))
