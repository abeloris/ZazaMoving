package es.zazamoving

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import es.zazamoving.core.Outcome
import es.zazamoving.core.bus.BusNetwork
import es.zazamoving.core.streets.StreetGraph
import es.zazamoving.core.transport.TramStop
import es.zazamoving.data.AlertsRepository
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.AppUpdater
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.LineRouteRepository
import es.zazamoving.data.PoiRepository
import es.zazamoving.data.StopRepository
import es.zazamoving.data.local.StopDatabase
import es.zazamoving.data.location.DeviceHeading
import es.zazamoving.data.location.DeviceLocation
import es.zazamoving.data.network.ConnectionProbe
import es.zazamoving.data.network.JourneyRemoteSource
import es.zazamoving.data.network.SharedLocationResolver
import es.zazamoving.data.network.ZaragozaRemoteSource
import es.zazamoving.data.network.getBytes
import es.zazamoving.data.network.zazaHttpClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cache

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Crea las dependencias de la app una sola vez, a mano (sin framework de inyección). */
class AppContainer(private val context: Context) {

    private val userAgent = buildString {
        append("ZazaMoving/${BuildConfig.VERSION_NAME} (Android")
        if (BuildConfig.CONTACT.isNotBlank()) append("; ${BuildConfig.CONTACT}")
        append(")")
    }

    // Caché HTTP pequeña: sólo guarda lo que el servidor permite (el RSS de Avanza, con ETag).
    private val httpClient by lazy { zazaHttpClient(userAgent, Cache(File(context.cacheDir, "http"), HTTP_CACHE_BYTES)) }

    private val database by lazy {
        Room.databaseBuilder(context, StopDatabase::class.java, "stops.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    private val zaragoza by lazy { ZaragozaRemoteSource(httpClient) }

    val preferences by lazy { AppPreferences(context.settingsDataStore) }

    val updater by lazy { AppUpdater(context, httpClient, preferences) }

    val stopRepository by lazy { StopRepository(zaragoza, database.stopDao(), preferences) }

    val arrivalsRepository by lazy {
        ArrivalsRepository(zaragoza, tramStopIds = { stopRepository.stops.first().filterIsInstance<TramStop>().map { it.key.apiId } })
    }

    val alertsRepository by lazy { AlertsRepository(zaragoza, stopRepository, File(context.filesDir, "alerts.json")) }

    val deviceLocation by lazy { DeviceLocation(context) }

    val deviceHeading by lazy { DeviceHeading(context) }

    val journeys by lazy { JourneyRemoteSource(httpClient, ::busNetwork, ::streets, arrivalsRepository) }

    /**
     * Pregunta a la vez a todos los servicios con una petición pequeña, para el
     * panel de diagnóstico. Lo que importa es lo que queda en ConnectionLog.
     */
    suspend fun probeConnections() = coroutineScope {
        ConnectionProbe.urls.map { url -> launch { httpClient.getBytes(url, accept = "*/*") } }.joinAll()
    }

    val pois by lazy { PoiRepository(httpClient) }

    val sharedLocations by lazy { SharedLocationResolver(httpClient, journeys) }

    val lineRoutes by lazy { LineRouteRepository(::busNetwork, zaragoza) }

    private val networkLock = Mutex()
    private var network: BusNetwork? = null

    /**
     * La red de bus urbano, leída una sola vez y compartida por el planificador
     * y los recorridos de línea (son ~200 KB de JSON).
     */
    private suspend fun busNetwork(): BusNetwork? = networkLock.withLock {
        network ?: loadBusNetwork()?.also { network = it }
    }

    private val streetsLock = Mutex()
    private var streetGraph: StreetGraph? = null

    /**
     * Las calles de Zaragoza para las rutas a pie y en bici del móvil (salen de
     * OpenStreetMap con `tools/street_graph.py`). Se cargan la primera vez que
     * hacen falta (~0,3 s) y se quedan en memoria (~17 MB).
     */
    private suspend fun streets(): StreetGraph? = streetsLock.withLock {
        streetGraph ?: withContext(Dispatchers.IO) {
            try {
                val bytes = context.assets.open("streets/graph.bin").use { it.readBytes() }
                withContext(Dispatchers.Default) { StreetGraph.read(bytes) }
            } catch (e: java.io.IOException) {
                null
            } catch (e: IllegalArgumentException) {
                null // red de otra versión: se siguen las rutas tal como llegan
            }
        }?.also { streetGraph = it }
    }

    /** La red de bus urbano que va en la app (sale del GTFS de Avanza con `tools/bus_network.py`). */
    private suspend fun loadBusNetwork(): BusNetwork? = withContext(Dispatchers.IO) {
        val json = try {
            context.assets.open("bus/network.json").bufferedReader().use { it.readText() }
        } catch (e: java.io.IOException) {
            return@withContext null
        }
        (BusNetwork.parse(json) as? Outcome.Success)?.value
    }
}

private const val HTTP_CACHE_BYTES = 4L * 1024 * 1024

val Context.appContainer: AppContainer
    get() = (applicationContext as ZazaMovingApplication).container
