package es.zazamoving.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import es.zazamoving.core.Outcome
import es.zazamoving.core.bus.BusNetwork
import es.zazamoving.core.streets.StreetGraph
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Los datos que van dentro de la app (assets): red de bus y calles. Se leen una vez. */
@Singleton
class OfflineData @Inject constructor(@ApplicationContext private val context: Context) {

    private val networkLock = Mutex()
    private var network: BusNetwork? = null

    /**
     * La red de bus urbano, leída una sola vez y compartida por el planificador
     * y los recorridos de línea (son ~200 KB de JSON; sale del GTFS de Avanza con
     * `tools/bus_network.py`).
     */
    suspend fun busNetwork(): BusNetwork? = networkLock.withLock {
        network ?: loadBusNetwork()?.also { network = it }
    }

    private val streetsLock = Mutex()
    private var streetGraph: StreetGraph? = null

    /**
     * Las calles de Zaragoza para las rutas a pie y en bici del móvil (salen de
     * OpenStreetMap con `tools/street_graph.py`). Se cargan la primera vez que
     * hacen falta (~0,3 s) y se quedan en memoria (~17 MB).
     */
    suspend fun streets(): StreetGraph? = streetsLock.withLock {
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

    private suspend fun loadBusNetwork(): BusNetwork? = withContext(Dispatchers.IO) {
        val json = try {
            context.assets.open("bus/network.json").bufferedReader().use { it.readText() }
        } catch (e: java.io.IOException) {
            return@withContext null
        }
        (BusNetwork.parse(json) as? Outcome.Success)?.value
    }
}
