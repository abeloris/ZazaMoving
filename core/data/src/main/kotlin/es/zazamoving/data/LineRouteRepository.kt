package es.zazamoving.data

import es.zazamoving.core.Outcome
import es.zazamoving.core.bus.BusNetwork
import es.zazamoving.core.bus.LineRoute
import es.zazamoving.data.network.ZaragozaRemoteSource
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Recorridos de bus: los urbanos del GTFS incluido (sin red, con su color oficial);
 * los rurales, del portal municipal. Se quedan en memoria.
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
