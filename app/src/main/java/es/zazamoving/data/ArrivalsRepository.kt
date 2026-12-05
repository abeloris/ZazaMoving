package es.zazamoving.data

import es.zazamoving.core.DataError
import es.zazamoving.core.NoLiveTimesReason
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.FreshestArrivals
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.data.network.ZaragozaRemoteSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Tiempos de llegada en directo. Sólo se guardan unos segundos: un tiempo
 * viejo es un dato falso.
 *
 * - Una misma parada pedida a la vez desde varios sitios (ficha, widget,
 *   planificador) hace una sola petición, y lo leído vale [FRESH_MILLIS].
 * - Bus: se pregunta directamente a Avanza. El portal municipal sólo hace de
 *   intermediario con ella (y muchas veces tarda 2 s en decir que no pudo
 *   hablarle), así que queda de respaldo si Avanza no contesta; si el portal
 *   también falla, se le deja de preguntar durante [CITY_BACKOFF_MILLIS]. Un
 *   fallo rápido (conexión cortada, 502/503) se reintenta una vez al momento.
 * - Bus de barrio rural: no hay tiempos en directo en ninguna fuente (y su
 *   número choca con postes urbanos: Avanza daría los de otro poste).
 * - Tranvía: la API a veces devuelve los tiempos del minuto anterior (ver
 *   [FreshestArrivals]); si pasa, se vuelve a preguntar y, si sigue igual,
 *   se da la respuesta más reciente ya vista.
 */
class ArrivalsRepository(
    private val remote: ZaragozaRemoteSource,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<StopKey, Deferred<Outcome<StopArrivals>>>()
    private val recent = ConcurrentHashMap<StopKey, Pair<Long, StopArrivals>>()
    private val cityDownUntil = AtomicLong(0)
    private val freshestTram = FreshestArrivals()

    /** Tiempos de todas las paradas del tranvía, de la última lectura conjunta. */
    data class TramBoard(val arrivals: Map<StopKey, StopArrivals>, val fetchedAt: Long)

    private val _tramBoard = MutableStateFlow<TramBoard?>(null)
    val tramBoard: StateFlow<TramBoard?> = _tramBoard.asStateFlow()

    /** La última lectura de los tiempos del tranvía falló (para explicarlo en el mapa). */
    private val _tramBoardFailing = MutableStateFlow(false)
    val tramBoardFailing: StateFlow<Boolean> = _tramBoardFailing.asStateFlow()
    private val boardLock = Mutex()

    /**
     * Lee de una vez los tiempos de las 50 paradas del tranvía (~4 KB) para el
     * mapa y las listas. De paso deja cada parada en [recent]: abrir su ficha
     * justo después no espera a la red. Si una parada llega con datos más
     * viejos que los ya vistos (ver [FreshestArrivals]), se queda la más nueva.
     */
    suspend fun refreshTramBoard() {
        if (!boardLock.tryLock()) return
        try {
            val board = (retryOnce(remote::tramBoard) as? Outcome.Success)?.value
            _tramBoardFailing.value = board == null
            if (board == null) {
                // Sin lectura nueva, unos minutos viejos serían minutos falsos: se dejan de enseñar.
                _tramBoard.value?.let { if (clock() - it.fetchedAt > BOARD_MAX_AGE_MILLIS) _tramBoard.value = null }
                return
            }
            val now = clock()
            val merged = board.associate { arrivals ->
                val freshest = if (freshestTram.isStale(arrivals)) freshestTram.newest(arrivals.key) ?: arrivals else arrivals
                freshest.key to freshest
            }
            merged.forEach { (key, value) -> recent[key] = now to value }
            _tramBoard.value = TramBoard(merged, now)
        } finally {
            boardLock.unlock()
        }
    }

    /**
     * Llegadas de [stop]. Con [force] (botón de actualizar) no se usa lo leído
     * hace un momento, pero sí se comparte una petición que ya esté en marcha.
     */
    suspend fun arrivals(stop: Stop, force: Boolean = false): Outcome<StopArrivals> {
        if (stop is BiziStation) return Outcome.Failure(DataError.MalformedResponse("Bizi no tiene llegadas"))
        if (!force) {
            recent[stop.key]?.let { (at, value) -> if (clock() - at < FRESH_MILLIS) return Outcome.Success(value) }
        }
        val request = inFlight.computeIfAbsent(stop.key) { scope.async { fetch(stop) } }
        return try {
            request.await().also { outcome ->
                if (outcome is Outcome.Success) recent[stop.key] = clock() to outcome.value
            }
        } finally {
            // Acabada (o abandonada por quien esperaba): la próxima vez se pide de nuevo.
            inFlight.remove(stop.key, request)
        }
    }

    private suspend fun fetch(stop: Stop): Outcome<StopArrivals> = when (stop) {
        // Barrio rural: el portal los lista sin `destinos` (rural-330.json no trae tiempos) y Avanza no los lleva.
        is BusStop -> if (stop.isRural) Outcome.Failure(DataError.NoLiveTimes(NoLiveTimesReason.RURAL_BUS)) else busArrivals(stop)
        is TramStop -> tramArrivals(stop)
        is BiziStation -> Outcome.Failure(DataError.MalformedResponse("Bizi no tiene llegadas"))
    }

    private suspend fun tramArrivals(stop: TramStop): Outcome<StopArrivals> {
        repeat(STALE_RETRIES + 1) {
            val outcome = retryOnce { remote.tramArrivals(stop.key.apiId) }
            if (outcome !is Outcome.Success || !freshestTram.isStale(outcome.value)) return outcome
        }
        // Sólo se llega aquí si hubo respuestas viejas, así que hay una más nueva guardada.
        return Outcome.Success(checkNotNull(freshestTram.newest(stop.key)))
    }

    /**
     * Primero Avanza, que contesta en ~1 s; el portal sólo hace de intermediario
     * suyo, así que se le pregunta únicamente si Avanza no responde (y no si
     * dice que no tiene tiempos para el poste: el portal diría lo mismo).
     */
    private suspend fun busArrivals(stop: BusStop): Outcome<StopArrivals> {
        val avanza = retryOnce { remote.avanzaArrivals(stop.key.apiId, stop.number) }
        if (avanza !is Outcome.Failure || avanza.error is DataError.NoLiveTimes) return avanza
        if (clock() < cityDownUntil.get()) return avanza
        val city = remote.busArrivals(stop.key.apiId).also(::noteCityHealth)
        return if (city is Outcome.Success) city else avanza
    }

    /** Si el portal no consigue hablar con Avanza, se deja de preguntarle un rato. */
    private fun noteCityHealth(outcome: Outcome<StopArrivals>) {
        val error = (outcome as? Outcome.Failure)?.error
        if (error == null) {
            cityDownUntil.set(0)
        } else if (error is DataError.UpstreamUnavailable || error is DataError.ServerRefused || error == DataError.Timeout) {
            cityDownUntil.set(clock() + CITY_BACKOFF_MILLIS)
        }
    }

    /** Repite una vez, tras una pausa corta, si el fallo es de los que se arreglan solos. */
    private suspend fun <T> retryOnce(request: suspend () -> Outcome<T>): Outcome<T> {
        val outcome = request()
        if (outcome !is Outcome.Failure || !outcome.error.isTransient) return outcome
        delay(RETRY_PAUSE_MILLIS)
        return request()
    }

    private companion object {
        /** Veces que se repite la petición si llega una respuesta vieja. */
        const val STALE_RETRIES = 2

        /** Lo leído vale esto para otra pantalla que pida la misma parada. */
        const val FRESH_MILLIS = 10_000L

        const val CITY_BACKOFF_MILLIS = 3 * 60_000L

        const val RETRY_PAUSE_MILLIS = 400L

        /** Más viejos que esto, los tiempos del tranvía dejan de enseñarse en mapa y listas. */
        const val BOARD_MAX_AGE_MILLIS = 2 * 60_000L
    }
}
