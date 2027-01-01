package es.zazamoving.data

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Freshness
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.data.local.StopDao
import es.zazamoving.data.local.StopEntity
import es.zazamoving.data.network.ZaragozaRemoteSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fuente única de paradas. Las pantallas observan la caché (Room), que emite al
 * momento aunque no haya red; un refresco escribe en la caché, que vuelve a
 * emitir. Ninguna pantalla habla con la red directamente.
 */
class StopRepository(
    private val remote: ZaragozaRemoteSource,
    private val dao: StopDao,
    private val preferences: AppPreferences,
) {
    private val refreshLock = Mutex()

    val stops: Flow<List<Stop>> = dao.observeAll()
        .map { rows -> rows.mapNotNull { it.toStop() } }
        .flowOn(Dispatchers.IO)

    fun stop(key: StopKey): Flow<Stop?> = dao.observe(key.encode()).map { it?.toStop() }.flowOn(Dispatchers.IO)

    /**
     * Refresca los [modes] que estén caducados (o todos si [force]).
     * Devuelve el primer error encontrado; los modos que sí se pudieron leer
     * quedan guardados igualmente.
     */
    suspend fun refresh(modes: Set<TransportMode>, force: Boolean): Outcome<Unit> =
        refreshByMode(modes, force).failed.values.firstOrNull()?.let { Outcome.Failure(it) } ?: Outcome.Success(Unit)

    /**
     * Las estaciones Bizi con bicis y anclajes de hace poco (se piden si toca), o
     * null si no se han podido leer hace [BIZI_USABLE_MILLIS]: un dato viejo
     * quitaría viajes que sí valen.
     */
    suspend fun recentBiziStations(): List<BiziStation>? {
        refresh(setOf(TransportMode.BIZI), force = false)
        val last = preferences.lastRefresh(TransportMode.BIZI) ?: return null
        if (System.currentTimeMillis() - last > BIZI_USABLE_MILLIS) return null
        return stops.first().filterIsInstance<BiziStation>()
    }

    /** Qué modos se intentaron y cuáles fallaron, para explicar un fallo a medias ("el tranvía no, lo demás sí"). */
    data class RefreshReport(val attempted: Set<TransportMode>, val failed: Map<TransportMode, DataError>) {
        val anySucceeded: Boolean get() = (attempted - failed.keys).isNotEmpty()
    }

    suspend fun refreshByMode(modes: Set<TransportMode>, force: Boolean): RefreshReport = refreshLock.withLock {
        val now = System.currentTimeMillis()
        val due = modes.filter { mode ->
            force || dao.count(mode.name) == 0 || Freshness.isStale(mode, preferences.lastRefresh(mode), now)
        }
        val failed: Map<TransportMode, DataError> = coroutineScope {
            due.map { mode -> mode to async { refreshMode(mode) } }.mapNotNull { (mode, job) -> job.await()?.let { mode to it } }.toMap()
        }
        RefreshReport(due.toSet(), failed)
    }

    private suspend fun refreshMode(mode: TransportMode): DataError? {
        val fetched: Outcome<List<Stop>> = when (mode) {
            TransportMode.BIZI -> remote.biziStations()
            TransportMode.BUS -> remote.busStops()
            TransportMode.TRAM -> remote.tramStops()
        }
        return when (fetched) {
            is Outcome.Failure -> fetched.error
            is Outcome.Success -> {
                // Una respuesta vacía no borra la caché: más vale un dato viejo que ninguno.
                if (fetched.value.isEmpty()) return DataError.MalformedResponse("listado vacío de $mode")
                // Ni uno a medias: si llega menos de la mitad de lo guardado, algo ha ido mal en el portal.
                val cached = dao.count(mode.name)
                if (fetched.value.size < cached / 2) return DataError.MalformedResponse("listado incompleto de $mode")
                try {
                    dao.replaceMode(mode.name, fetched.value.map { StopEntity.from(it) })
                    preferences.setLastRefresh(mode, System.currentTimeMillis())
                    null
                } catch (e: android.database.SQLException) {
                    DataError.LocalStorageFailure(e.message ?: "sqlite")
                }
            }
        }
    }

    private companion object {
        const val BIZI_USABLE_MILLIS = 5 * 60_000L
    }
}
