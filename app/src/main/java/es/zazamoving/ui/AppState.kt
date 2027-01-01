package es.zazamoving.ui

import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.BundleCompat
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.core.designsystem.R as DR
import es.zazamoving.core.ui.R as UiR

/** Las cinco pestañas de la barra de abajo. */
enum class AppTab(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    MAP(UiR.string.nav_map, DR.drawable.ic_tab_map, DR.drawable.ic_tab_map_filled),
    NEARBY(UiR.string.nav_list, DR.drawable.ic_tab_nearby, DR.drawable.ic_tab_nearby_filled),
    FAVOURITES(UiR.string.nav_favourites, DR.drawable.ic_tab_favourites, DR.drawable.ic_tab_favourites_filled),
    ALERTS(UiR.string.nav_alerts, DR.drawable.ic_tab_alerts, DR.drawable.ic_tab_alerts_filled),
    SETTINGS(UiR.string.nav_settings, DR.drawable.ic_tab_settings, DR.drawable.ic_tab_settings_filled),
}

/** Quién abrió el buscador de sitios: a quién va el sitio elegido. */
enum class PlaceRequest { MAP, JOURNEY_FROM, JOURNEY_TO, FAVOURITES }

/** Las pantallas que tapan las pestañas (Navigation 3): buscador y planificador. */
sealed interface Overlay {
    /** Debajo de todo: nada encima de las pestañas. */
    data object Closed : Overlay

    data class Search(val request: PlaceRequest, val hint: String, val allowMyLocation: Boolean) : Overlay

    /** Sin [from], sale de "mi ubicación". */
    data class Journey(val from: PlacePoint?, val to: PlacePoint?) : Overlay
}

/** La ficha de una parada abierta; desde el mapa no ofrece "Ver en el mapa". */
data class StopSheet(val key: String, val fromMap: Boolean)

/**
 * Lo que se ve de la app: pestaña, pantallas encima y hojas abiertas. Vive en la
 * actividad (el mapa, la notificación y el widget también navegan) y se guarda al recrearla.
 */
class AppState(saved: Bundle?) {
    var tab by mutableStateOf(AppTab.MAP)
        private set

    /** Pila de Navigation 3; siempre empieza por [Overlay.Closed]. */
    val overlays = mutableStateListOf<Overlay>(Overlay.Closed)

    var stopSheet by mutableStateOf<StopSheet?>(null)
    var connectionOpen by mutableStateOf(false)
    val snackbar = SnackbarHostState()

    /** Sobre la pantalla de bloqueo solo se ve el mapa con la ruta. */
    var locked = false

    init {
        saved?.let(::restore)
    }

    fun selectTab(target: AppTab) {
        if (locked && target != AppTab.MAP) return
        tab = target
    }

    fun open(overlay: Overlay) {
        overlays += overlay
    }

    fun back() {
        if (overlays.size > 1) overlays.removeAt(overlays.lastIndex)
    }

    /** Cierra buscador y planificador. */
    fun closeOverlays() {
        if (overlays.size > 1) overlays.removeRange(1, overlays.size)
    }

    /** Vuelve al mapa sin nada encima. */
    fun showMap() {
        closeOverlays()
        stopSheet = null
        tab = AppTab.MAP
    }

    fun save(out: Bundle) {
        out.putString(KEY_TAB, tab.name)
        out.putParcelableArrayList(KEY_OVERLAYS, ArrayList(overlays.drop(1).map(::toBundle)))
        stopSheet?.let {
            out.putString(KEY_STOP, it.key)
            out.putBoolean(KEY_STOP_FROM_MAP, it.fromMap)
        }
        out.putBoolean(KEY_CONNECTION, connectionOpen)
    }

    private fun restore(saved: Bundle) {
        tab = saved.getString(KEY_TAB)?.let { name -> AppTab.entries.firstOrNull { it.name == name } } ?: AppTab.MAP
        BundleCompat.getParcelableArrayList(saved, KEY_OVERLAYS, Bundle::class.java)?.mapNotNullTo(overlays, ::fromBundle)
        stopSheet = saved.getString(KEY_STOP)?.let { StopSheet(it, saved.getBoolean(KEY_STOP_FROM_MAP)) }
        connectionOpen = saved.getBoolean(KEY_CONNECTION)
    }

    private fun toBundle(overlay: Overlay): Bundle = Bundle().apply {
        when (overlay) {
            Overlay.Closed -> Unit
            is Overlay.Search -> {
                putString(KEY_TYPE, TYPE_SEARCH)
                putString(KEY_REQUEST, overlay.request.name)
                putString(KEY_HINT, overlay.hint)
                putBoolean(KEY_MY_LOCATION, overlay.allowMyLocation)
            }
            is Overlay.Journey -> {
                putString(KEY_TYPE, TYPE_JOURNEY)
                putBundle(KEY_FROM, overlay.from?.toBundle())
                putBundle(KEY_TO, overlay.to?.toBundle())
            }
        }
    }

    private fun fromBundle(bundle: Bundle): Overlay? = when (bundle.getString(KEY_TYPE)) {
        TYPE_SEARCH -> Overlay.Search(
            PlaceRequest.valueOf(bundle.getString(KEY_REQUEST) ?: return null),
            bundle.getString(KEY_HINT).orEmpty(),
            bundle.getBoolean(KEY_MY_LOCATION),
        )
        TYPE_JOURNEY -> Overlay.Journey(bundle.getBundle(KEY_FROM)?.let(PlacePoint::fromBundle), bundle.getBundle(KEY_TO)?.let(PlacePoint::fromBundle))
        else -> null
    }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_OVERLAYS = "overlays"
        const val KEY_STOP = "stop"
        const val KEY_STOP_FROM_MAP = "stop_from_map"
        const val KEY_CONNECTION = "connection"
        const val KEY_TYPE = "type"
        const val KEY_REQUEST = "request"
        const val KEY_HINT = "hint"
        const val KEY_MY_LOCATION = "my_location"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val TYPE_SEARCH = "search"
        const val TYPE_JOURNEY = "journey"
    }
}
