package es.zazamoving.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.PlanOptions
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.core.navigation.Onboard
import es.zazamoving.core.places.FolderCodec
import es.zazamoving.core.places.PlaceEdits
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.places.SavedPlaceCodec
import es.zazamoving.core.settings.ThemeColor
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Encuadre del mapa, para abrirlo donde se dejó. */
data class MapFraming(val centre: Coordinates, val zoom: Double)

/** Lo que hace falta antes de pintar la primera pantalla, leído de una vez. */
data class StartupSettings(val mode: ThemeMode, val color: ThemeColor, val framing: MapFraming?, val pureBlack: Boolean = false)

/** Favoritos, modos visibles, tema, lugares guardados y marcas de refresco, en DataStore. */
class AppPreferences(private val store: DataStore<Preferences>) {

    val favourites: Flow<Set<StopKey>> = store.data.map { prefs ->
        prefs[FAVOURITES].orEmpty().mapNotNull { StopKey.decode(it) }.toSet()
    }

    suspend fun toggleFavourite(key: StopKey) {
        store.edit { prefs ->
            val current = prefs[FAVOURITES].orEmpty()
            val encoded = key.encode()
            prefs[FAVOURITES] = if (encoded in current) current - encoded else current + encoded
        }
    }

    /**
     * Orden elegido a mano para las favoritas (arrastrando en Favoritos), con
     * claves codificadas. Las que no estén aquí van al final. Puede tener
     * claves ya quitadas de favoritos: no estorban.
     */
    val favouritesOrder: Flow<List<String>> = store.data.map { prefs ->
        prefs[FAVOURITES_ORDER].orEmpty().split('\n').filter { it.isNotEmpty() }
    }

    suspend fun setFavouritesOrder(keys: List<String>) = set(FAVOURITES_ORDER, keys.joinToString("\n"))

    /** Favoritas por cercanía (por defecto) o en el orden elegido a mano. */
    val favouritesNearbyFirst: Flow<Boolean> = flag(FAVOURITES_NEARBY_FIRST, default = true)

    suspend fun setFavouritesNearbyFirst(value: Boolean) = set(FAVOURITES_NEARBY_FIRST, value)

    /** Modos que se muestran. Por defecto, todos. */
    val visibleModes: Flow<Set<TransportMode>> = store.data.map { prefs ->
        val saved = prefs[VISIBLE_MODES] ?: return@map TransportMode.entries.toSet()
        TransportMode.entries.filter { it.name in saved }.toSet()
    }

    suspend fun setModeVisible(mode: TransportMode, visible: Boolean) {
        store.edit { prefs ->
            val current = prefs[VISIBLE_MODES] ?: TransportMode.entries.map { it.name }.toSet()
            prefs[VISIBLE_MODES] = if (visible) current + mode.name else current - mode.name
        }
    }

    suspend fun lastRefresh(mode: TransportMode): Long? = store.data.first()[refreshKey(mode)]

    suspend fun setLastRefresh(mode: TransportMode, millis: Long) = set(refreshKey(mode), millis)

    val themeMode: Flow<ThemeMode> = store.data.map(::themeModeOf)

    suspend fun setThemeMode(mode: ThemeMode) = set(THEME, mode.name)

    val themeColor: Flow<ThemeColor> = store.data.map { ThemeColor.fromName(it[THEME_COLOR]) }

    suspend fun setThemeColor(color: ThemeColor) = set(THEME_COLOR, color.name)

    /** En modo oscuro, negro puro (pantallas OLED). */
    val pureBlack: Flow<Boolean> = store.data.map { it[PURE_BLACK] ?: false }

    suspend fun setPureBlack(value: Boolean) = set(PURE_BLACK, value)

    suspend fun startup(): StartupSettings {
        val prefs = store.data.first()
        val framing = prefs[MAP_LAT]?.let { lat ->
            val lon = prefs[MAP_LON] ?: return@let null
            MapFraming(Coordinates(lat, lon), prefs[MAP_ZOOM] ?: 13.0)
        }
        return StartupSettings(
            mode = themeModeOf(prefs),
            color = ThemeColor.fromName(prefs[THEME_COLOR]),
            framing = framing,
            pureBlack = prefs[PURE_BLACK] ?: false,
        )
    }

    suspend fun setMapFraming(framing: MapFraming) {
        store.edit {
            it[MAP_LAT] = framing.centre.latitude
            it[MAP_LON] = framing.centre.longitude
            it[MAP_ZOOM] = framing.zoom
        }
    }

    /** Ubicaciones como un botón cada una en el mapa (si no, un botón con la lista). */
    val placesAsButtons: Flow<Boolean> = flag(PLACES_AS_BUTTONS)

    suspend fun setPlacesAsButtons(value: Boolean) = set(PLACES_AS_BUTTONS, value)

    /** Botones de ubicaciones plegados en el de marcador (para cuando hay muchos). */
    val placesCollapsed: Flow<Boolean> = flag(PLACES_COLLAPSED)

    suspend fun setPlacesCollapsed(value: Boolean) = set(PLACES_COLLAPSED, value)

    /** El aviso de horas de bus aproximadas ya se leyó y cerró: no vuelve a salir. */
    val busNoticeDismissed: Flow<Boolean> = flag(BUS_NOTICE_DISMISSED)

    suspend fun setBusNoticeDismissed() = set(BUS_NOTICE_DISMISSED, true)

    /** Avisos de servicio ya vistos en la pestaña Avisos (sus ids), para marcar sólo los nuevos. */
    val seenAlerts: Flow<Set<String>> = store.data.map { it[SEEN_ALERTS].orEmpty() }

    /** Se guardan sólo los vigentes: así la lista no crece sin fin. */
    suspend fun setSeenAlerts(ids: Set<String>) = set(SEEN_ALERTS, ids)

    /**
     * "Llevo una Bizi": las estaciones se colorean por anclajes libres. Se
     * guarda porque se sigue llevando la bici aunque se cierre la app.
     */
    val ridingBike: Flow<Boolean> = flag(RIDING_BIKE)

    suspend fun setRidingBike(value: Boolean) = set(RIDING_BIKE, value)

    /**
     * Navegación (todas activadas por defecto): buscar otra estación Bizi si la
     * de llegada se llena y no dejar que se apague la pantalla.
     */
    val smartBiziStations: Flow<Boolean> = flag(SMART_BIZI, default = true)

    suspend fun setSmartBiziStations(value: Boolean) = set(SMART_BIZI, value)

    /** El abono de Bizi, para los avisos del cronómetro (por defecto anual o mensual, el más común). */
    val biziPass: Flow<BiziPass> = store.data.map { prefs -> BiziPass.entries.firstOrNull { it.name == prefs[BIZI_PASS] } ?: BiziPass.YEAR_OR_MONTH }

    suspend fun setBiziPass(pass: BiziPass) = set(BIZI_PASS, pass.name)

    /**
     * Navegando, el tramo en el que se ha dicho "ya voy" (bici, bus o
     * tranvía) y desde cuándo: el cronómetro de la Bizi sigue aunque Android
     * cierre la app. Vacío = no se va en nada.
     */
    val onboard: Flow<Onboard?> = store.data.map { Onboard.decode(it[ONBOARD]) }

    suspend fun setOnboard(value: Onboard?) {
        store.edit { if (value == null) it.remove(ONBOARD) else it[ONBOARD] = value.encode() }
    }

    val navKeepScreenOn: Flow<Boolean> = flag(NAV_KEEP_SCREEN_ON, default = true)

    suspend fun setNavKeepScreenOn(value: Boolean) = set(NAV_KEEP_SCREEN_ON, value)

    /** Comercios y sitios de OSM, discretos, con mucho zoom en el mapa. */
    val showPois: Flow<Boolean> = flag(SHOW_POIS, default = true)

    suspend fun setShowPois(value: Boolean) = set(SHOW_POIS, value)

    /** Navegando, se oculta la barra de pestañas (más mapa a la vista). */
    val navHideTabs: Flow<Boolean> = flag(NAV_HIDE_TABS, default = true)

    suspend fun setNavHideTabs(value: Boolean) = set(NAV_HIDE_TABS, value)

    /** Inclinar el mapa (edificios en 3D) al empezar a navegar. Desactivado por defecto. */
    val navTilt3d: Flow<Boolean> = flag(NAV_TILT_3D, default = false)

    suspend fun setNavTilt3d(value: Boolean) = set(NAV_TILT_3D, value)

    /** La explicación de la primera navegación ya se enseñó. */
    val navIntroShown: Flow<Boolean> = flag(NAV_INTRO_SHOWN)

    suspend fun setNavIntroShown() = set(NAV_INTRO_SHOWN, true)

    /** Para usuarios técnicos: panel con el estado de cada servidor y aviso en el mapa si alguno falla. */
    val connectionDiagnostics: Flow<Boolean> = flag(CONNECTION_DIAGNOSTICS)

    suspend fun setConnectionDiagnostics(value: Boolean) = set(CONNECTION_DIAGNOSTICS, value)

    /** Ritmo al andar y rutas accesibles, para el planificador. */
    val planOptions: Flow<PlanOptions> = store.data.map { prefs ->
        PlanOptions(
            pace = WalkingPace.entries.firstOrNull { it.name == prefs[WALKING_PACE] } ?: WalkingPace.NORMAL,
            accessible = prefs[ACCESSIBLE_ROUTES] ?: false,
            preferBikeLanes = prefs[PREFER_BIKE_LANES] ?: true,
        )
    }

    suspend fun setWalkingPace(pace: WalkingPace) = set(WALKING_PACE, pace.name)

    suspend fun setAccessibleRoutes(value: Boolean) = set(ACCESSIBLE_ROUTES, value)

    suspend fun setPreferBikeLanes(value: Boolean) = set(PREFER_BIKE_LANES, value)

    suspend fun updatePlace(id: String, name: String, icon: String, folder: String) =
        editPlaces { places -> places.map { if (it.id == id) it.copy(name = name, icon = icon, folder = folder) else it } }

    suspend fun whatsNewSeen(): Int = store.data.first()[WHATS_NEW_SEEN] ?: 0

    suspend fun setWhatsNewSeen(versionCode: Int) = set(WHATS_NEW_SEEN, versionCode)

    /** Buscar versiones nuevas al abrir la app (una vez al día). */
    val autoUpdates: Flow<Boolean> = flag(AUTO_UPDATES, default = true)

    suspend fun setAutoUpdates(value: Boolean) = set(AUTO_UPDATES, value)

    suspend fun updateCheckedAt(): Long = store.data.first()[UPDATE_CHECKED_AT] ?: 0L

    suspend fun setUpdateCheckedAt(millis: Long) = set(UPDATE_CHECKED_AT, millis)

    /** Versión a la que se dijo "Ahora no": no se vuelve a ofrecer sola. */
    suspend fun updateDismissed(): String? = store.data.first()[UPDATE_DISMISSED]

    suspend fun setUpdateDismissed(version: String) = set(UPDATE_DISMISSED, version)

    /** Lugares guardados, en el orden en que se crearon. */
    val savedPlaces: Flow<List<SavedPlace>> = store.data.map { SavedPlaceCodec.decode(it[SAVED_PLACES]) }

    suspend fun addPlace(place: SavedPlace) = editPlaces { it + place }

    /** Los sitios de un fichero, al final, con sus carpetas nuevas (en una sola escritura). */
    suspend fun importPlaces(places: List<SavedPlace>, newFolders: List<String>) = editAll { folders, saved ->
        (folders + newFolders.filter { name -> folders.none { it.name == name } }.map { PlaceFolder(it) }) to (saved + places)
    }

    /**
     * Carpetas en orden, con su icono; incluye las vacías y las que sólo salen
     * en algún sitio. (La clave se llama así porque antes sólo guardaba iconos;
     * el formato es el mismo.)
     */
    val folders: Flow<List<PlaceFolder>> = store.data.map { prefs ->
        FolderCodec.merge(FolderCodec.decode(prefs[FOLDER_ICONS]), SavedPlaceCodec.decode(prefs[SAVED_PLACES]))
    }

    /** Cambia sitios y carpetas a la vez, en una sola escritura. */
    private suspend fun editAll(change: (List<PlaceFolder>, List<SavedPlace>) -> Pair<List<PlaceFolder>, List<SavedPlace>>) {
        store.edit { prefs ->
            val places = SavedPlaceCodec.decode(prefs[SAVED_PLACES])
            val folders = FolderCodec.merge(FolderCodec.decode(prefs[FOLDER_ICONS]), places)
            val (newFolders, newPlaces) = change(folders, places)
            prefs[FOLDER_ICONS] = FolderCodec.encode(newFolders)
            prefs[SAVED_PLACES] = SavedPlaceCodec.encode(newPlaces)
        }
    }

    suspend fun addFolder(name: String) = editAll { folders, places ->
        val clean = SavedPlace.cleanName(name)
        (if (clean.isEmpty() || folders.any { it.name == clean }) folders else folders + PlaceFolder(clean)) to places
    }

    suspend fun setFolderIcon(folder: String, icon: String) = editAll { folders, places ->
        folders.map { if (it.name == folder) it.copy(icon = icon) else it } to places
    }

    suspend fun renameFolder(old: String, new: String) = editAll { folders, places -> PlaceEdits.renameFolder(folders, places, old, new) }

    suspend fun deleteFolder(name: String) = editAll { folders, places -> PlaceEdits.deleteFolder(folders, places, name) }

    /** Vuelve a un estado anterior (deshacer un borrado grande). */
    suspend fun restorePlaces(folders: List<PlaceFolder>, places: List<SavedPlace>) = editAll { _, _ -> folders to places }

    suspend fun deleteFolderWithPlaces(name: String) = editAll { folders, places -> PlaceEdits.deleteFolderWithPlaces(folders, places, name) }

    suspend fun undoImport(ids: Set<String>, createdFolders: List<String>) =
        editAll { folders, places -> PlaceEdits.undoImport(folders, places, ids, createdFolders) }

    suspend fun orderFolders(names: List<String>) = editAll { folders, places -> PlaceEdits.orderFolders(folders, names) to places }

    /** Tras arrastrar: ids en su nuevo orden con la carpeta en la que han quedado. */
    suspend fun reorderPlaces(order: List<Pair<String, String>>) = editAll { folders, places -> folders to PlaceEdits.reorder(places, order) }

    suspend fun removePlace(id: String) = editPlaces { places -> places.filterNot { it.id == id } }

    private suspend fun editPlaces(change: (List<SavedPlace>) -> List<SavedPlace>) = editAll { folders, places -> folders to change(places) }

    private fun themeModeOf(prefs: Preferences) = ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: ThemeMode.SYSTEM

    private fun flag(key: Preferences.Key<Boolean>, default: Boolean = false): Flow<Boolean> = store.data.map { it[key] ?: default }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        store.edit { it[key] = value }
    }

    private fun refreshKey(mode: TransportMode) = longPreferencesKey("last_refresh_${mode.name}")

    private companion object {
        val FAVOURITES = stringSetPreferencesKey("favourites")
        val FAVOURITES_ORDER = stringPreferencesKey("favourites_order")
        val FAVOURITES_NEARBY_FIRST = booleanPreferencesKey("favourites_nearby_first")
        val PURE_BLACK = booleanPreferencesKey("pure_black")
        val VISIBLE_MODES = stringSetPreferencesKey("visible_modes")
        val THEME = stringPreferencesKey("theme")
        val SAVED_PLACES = stringPreferencesKey("saved_places")
        /** versionCode cuyas novedades ya se enseñaron. */
        val WHATS_NEW_SEEN = intPreferencesKey("whats_new_seen")
        val FOLDER_ICONS = stringPreferencesKey("folder_icons")
        val THEME_COLOR = stringPreferencesKey("theme_color")
        val MAP_LAT = doublePreferencesKey("map_lat")
        val MAP_LON = doublePreferencesKey("map_lon")
        val MAP_ZOOM = doublePreferencesKey("map_zoom")
        val PLACES_AS_BUTTONS = booleanPreferencesKey("places_as_buttons")
        val PLACES_COLLAPSED = booleanPreferencesKey("places_collapsed")
        val RIDING_BIKE = booleanPreferencesKey("riding_bike")
        val BUS_NOTICE_DISMISSED = booleanPreferencesKey("bus_notice_dismissed")
        val WALKING_PACE = stringPreferencesKey("walking_pace")
        val ACCESSIBLE_ROUTES = booleanPreferencesKey("accessible_routes")
        val PREFER_BIKE_LANES = booleanPreferencesKey("prefer_bike_lanes")
        val SEEN_ALERTS = stringSetPreferencesKey("seen_alerts")
        val CONNECTION_DIAGNOSTICS = booleanPreferencesKey("connection_diagnostics")
        val SMART_BIZI = booleanPreferencesKey("nav_smart_bizi")
        val BIZI_PASS = stringPreferencesKey("bizi_pass")
        val ONBOARD = stringPreferencesKey("nav_onboard")
        val NAV_KEEP_SCREEN_ON = booleanPreferencesKey("nav_keep_screen_on")
        val NAV_INTRO_SHOWN = booleanPreferencesKey("nav_intro_shown")
        val NAV_HIDE_TABS = booleanPreferencesKey("nav_hide_tabs")
        val NAV_TILT_3D = booleanPreferencesKey("nav_tilt_3d")
        val SHOW_POIS = booleanPreferencesKey("show_pois")
        val AUTO_UPDATES = booleanPreferencesKey("auto_updates")
        val UPDATE_CHECKED_AT = longPreferencesKey("update_checked_at")
        val UPDATE_DISMISSED = stringPreferencesKey("update_dismissed")
    }
}
