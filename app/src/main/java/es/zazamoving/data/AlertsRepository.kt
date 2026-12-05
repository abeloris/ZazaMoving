package es.zazamoving.data

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.AlertsSnapshot
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.BusStop
import es.zazamoving.data.network.ZaragozaRemoteSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Avisos guardados más lo que está pasando ahora con cada fuente. */
data class AlertsState(
    val snapshot: AlertsSnapshot = AlertsSnapshot(),
    val loaded: Boolean = false,
    val refreshing: Set<AlertSource> = emptySet(),
    val errors: Map<AlertSource, DataError> = emptyMap(),
)

/**
 * Avisos de servicio de las dos fuentes (paneles del tranvía y alteraciones
 * de Avanza).
 *
 * Cada fuente se refresca por su cuenta y a su ritmo ([maxAge]): los paneles
 * del tranvía cambian en minutos, los desvíos de bus en horas. Lo leído se
 * guarda en disco y se enseña al momento al abrir la app; un fallo de una
 * fuente deja sus avisos anteriores y no toca las otras. Va en su propio
 * ámbito: salir de la pantalla no corta una lectura lenta a medias.
 */
class AlertsRepository(
    private val remote: ZaragozaRemoteSource,
    private val stops: StopRepository,
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AlertsState())
    val state: StateFlow<AlertsState> = _state.asStateFlow()

    private val loadLock = Mutex()
    private val sourceLocks = AlertSource.entries.associateWith { Mutex() }
    private val attemptedAt = java.util.concurrent.ConcurrentHashMap<AlertSource, Long>()

    init {
        scope.launch { load() }
    }

    /** Pide, sin esperar, las fuentes caducadas (o todas con [force]). */
    fun refreshInBackground(force: Boolean = false) {
        scope.launch { refresh(force) }
    }

    /** Refresca las fuentes caducadas (o todas con [force]) a la vez, y espera a que acaben. */
    suspend fun refresh(force: Boolean = false) {
        load()
        val now = clock()
        val due = AlertSource.entries.filter { source ->
            val stale = _state.value.snapshot.fetchedAt[source]?.let { now - it >= maxAge(source) } ?: true
            // Si la última vez falló, no se insiste en cada vuelta: se espera un poco.
            val rested = attemptedAt[source]?.let { now - it >= minOf(maxAge(source), RETRY_MILLIS) } ?: true
            force || (stale && rested)
        }
        if (due.isEmpty()) return
        withContext(scope.coroutineContext) { due.map { async { refreshSource(it) } }.awaitAll() }
    }

    private suspend fun refreshSource(source: AlertSource) {
        val lock = sourceLocks.getValue(source)
        if (!lock.tryLock()) return // ya se está leyendo
        try {
            _state.update { it.copy(refreshing = it.refreshing + source) }
            val now = clock()
            attemptedAt[source] = now
            val outcome: Outcome<List<ServiceAlert>> = when (source) {
                AlertSource.TRAM -> remote.tramAlerts()
                AlertSource.BUS -> remote.busAlerts(knownBusLines())
            }
            _state.update { current ->
                when (outcome) {
                    is Outcome.Success -> current.copy(
                        snapshot = current.snapshot.replace(source, outcome.value, now),
                        errors = current.errors - source,
                    )
                    is Outcome.Failure -> current.copy(errors = current.errors + (source to outcome.error))
                }
            }
            if (outcome is Outcome.Success) save(_state.value.snapshot)
        } finally {
            _state.update { it.copy(refreshing = it.refreshing - source) }
            lock.unlock()
        }
    }

    /** Las líneas de los postes, para no tomar por línea cualquier número de un texto. */
    private suspend fun knownBusLines(): Set<String> =
        stops.stops.first().filterIsInstance<BusStop>().flatMap { it.lines }.toSet()

    private suspend fun load() = loadLock.withLock {
        if (_state.value.loaded) return@withLock
        val saved = withContext(Dispatchers.IO) {
            try {
                if (file.exists()) file.readText() else null
            } catch (e: IOException) {
                null
            }
        }
        val snapshot = AlertsSnapshot.decode(saved)
        _state.update { current ->
            // Si algo ya llegó de la red mientras se leía el disco, gana lo nuevo.
            val merged = AlertSource.entries.fold(snapshot) { acc, source ->
                val fresh = current.snapshot.fetchedAt[source] ?: return@fold acc
                acc.replace(source, current.snapshot.of(source), fresh)
            }
            current.copy(snapshot = merged, loaded = true)
        }
    }

    private suspend fun save(snapshot: AlertsSnapshot) = withContext(Dispatchers.IO) {
        try {
            val temporary = File(file.parentFile, file.name + ".tmp")
            temporary.writeText(snapshot.encode())
            if (!temporary.renameTo(file)) {
                file.delete()
                temporary.renameTo(file)
            }
        } catch (e: IOException) {
            // Sin copia en disco sólo se pierde el arranque instantáneo; los avisos siguen en memoria.
        }
    }

    private companion object {
        const val RETRY_MILLIS = 5 * 60_000L

        fun maxAge(source: AlertSource): Long = when (source) {
            AlertSource.TRAM -> 2 * 60_000L
            AlertSource.BUS -> 15 * 60_000L
        }
    }
}
