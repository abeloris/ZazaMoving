package es.zazamoving.data

import es.zazamoving.data.network.ConnectionProbe
import es.zazamoving.data.network.getBytes
import javax.inject.Inject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Pregunta a la vez a todos los servicios con una petición pequeña, para el
 * panel de diagnóstico. Lo que importa es lo que queda en ConnectionLog.
 */
class ConnectionChecker @Inject constructor(private val client: OkHttpClient) {
    suspend fun probe() = coroutineScope {
        ConnectionProbe.urls.map { url -> launch { client.getBytes(url, accept = "*/*") } }.joinAll()
    }
}
