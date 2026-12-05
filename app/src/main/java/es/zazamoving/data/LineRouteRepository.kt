package es.zazamoving.data

import es.zazamoving.core.Outcome
import es.zazamoving.core.bus.BusNetwork
import es.zazamoving.core.bus.LineRoute
import es.zazamoving.data.network.ZaragozaRemoteSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Recorridos de las líneas de bus. Las urbanas salen de la red que va dentro
 * de la app (GTFS de Avanza): al momento, sin red y con su color oficial. Las
 * de barrio rural no están en ese GTFS y se piden al portal municipal. Lo
 * leído se queda en memoria: los trazados no cambian mientras la app está abierta.
 */
class LineRouteRepository(
    private val network: suspend () -> BusNetwork?,
    private val remote: ZaragozaRemoteSource,
) {
    private val cache = ConcurrentHashMap<String, LineRoute>()

    suspend fun route(line: String): Outcome<LineRoute?> {
        val key = line.uppercase()
        cache[key]?.let { return Outcome.Success(it) }
        val bundled = network()?.let { withContext(Dispatchers.Default) { LineRoute.fromNetwork(it, line) } }
        val outcome = if (bundled != null) Outcome.Success(bundled) else remote.lineRoute(line)
        (outcome as? Outcome.Success)?.value?.let { cache[key] = it }
        return outcome
    }
}
