package es.zazamoving.data

import es.zazamoving.core.DataError
import es.zazamoving.core.NoLiveTimesReason
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.ArrivalAge
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.FreshestArrivals
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.zaragoza.TramSchedule
import es.zazamoving.data.network.ZaragozaRemoteSource
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Tiempos de llegada en directo. Sólo se guardan unos segundos: un tiempo viejo es falso.
 *
 * - Peticiones simultáneas a una parada se comparten; lo leído vale [FRESH_MILLIS].
 * - Bus: primero Avanza; el portal municipal (que sólo le hace de proxy) de respaldo,
 *   con pausa de [CITY_BACKOFF_MILLIS] si falla. Los rurales no tienen tiempos.
 * - Tranvía: el Ayuntamiento a veces da los del minuto anterior ([FreshestArrivals])
 *   y siempre con medio minuto o más de retraso ([ArrivalAge]); si no da ninguno,
 *   el horario de Transitous ([TramSchedule]).
 */
class ArrivalsRepository(
    private val remote: ZaragozaRemoteSource,
    /** Andenes del tranvía (números del Ayuntamiento), para el horario de respaldo de todo el tranvía. */
    private val tramStopIds: suspend () -> List<String> = { emptyList() },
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
     * Todo el tranvía en una petición (~4 KB) para el mapa y las listas; de paso
     * deja cada parada en [recent] para que su ficha abra sin esperar.
     */
    suspend fun refreshTramBoard() {
        if (!boardLock.tryLock()) return
        try {
            val live = (retryOnce(remote::tramBoard) as? Outcome.Success)?.value
            // Sin tiempos del Ayuntamiento (caído o todo vacío), el horario de Transitous.
            val board = if (live != null && live.any { it.arrivals.isNotEmpty() }) {
                live
            } else {
                scheduleBoard(live?.map { it.key.apiId } ?: tramStopIds(), live)
                    ?: live
            }
            _tramBoardFailing.value = board == null
            if (board == null) {
                // Sin lectura nueva, unos minutos viejos serían minutos falsos: se dejan de enseñar.
                _tramBoard.value?.let { if (clock() - it.fetchedAt > BOARD_MAX_AGE_MILLIS) _tramBoard.value = null }
                return
            }
            val now = clock()
            val merged = board.associate { arrivals ->
                val freshest = if (freshestTram.isStale(arrivals)) freshestTram.newest(arrivals.key) ?: arrivals else arrivals
                freshest.key to ArrivalAge.at(freshest, now)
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

    /**
     * Los del Ayuntamiento; si no da ninguno y el horario dice que pasa un tranvía
     * pronto, el horario. De noche se queda lo del Ayuntamiento.
     */
    private suspend fun tramArrivals(stop: TramStop): Outcome<StopArrivals> {
        val city = cityTramArrivals(stop).let { outcome ->
            if (outcome is Outcome.Success) Outcome.Success(ArrivalAge.at(outcome.value, clock())) else outcome
        }
        if (city is Outcome.Success && city.value.arrivals.isNotEmpty()) return city
        val planned = scheduleArrivals(stop.key.apiId) ?: return city
        if (planned.arrivals.none { it.estimate.isWithin(SCHEDULE_SOON_MINUTES) }) return city
        // Los avisos de los paneles, si el Ayuntamiento los dio, se conservan.
        val messages = (city as? Outcome.Success)?.value?.messages.orEmpty()
        return Outcome.Success(planned.copy(messages = messages))
    }

    private suspend fun cityTramArrivals(stop: TramStop): Outcome<StopArrivals> {
        repeat(STALE_RETRIES + 1) {
            val outcome = retryOnce { remote.tramArrivals(stop.key.apiId) }
            if (outcome !is Outcome.Success || !freshestTram.isStale(outcome.value)) return outcome
        }
        // Sólo se llega aquí si hubo respuestas viejas, así que hay una más nueva guardada.
        return Outcome.Success(checkNotNull(freshestTram.newest(stop.key)))
    }

    /** Horario de Transitous por andén: hora de lectura y pasos (a veces llega el andén de enfrente de regalo). */
    private val schedules = ConcurrentHashMap<String, Pair<Long, List<TramSchedule.Departure>>>()

    /** Si Transitous falla, no se le vuelve a preguntar hasta esta hora. */
    private val scheduleDownUntil = AtomicLong(0)

    /** Pocas peticiones a la vez a Transitous (es un servicio comunitario). */
    private val scheduleGate = Semaphore(SCHEDULE_PARALLEL)

    /**
     * Los próximos pasos previstos de un andén, del horario guardado si aún
     * cubre un rato; si no, se pide. `null` si Transitous no contesta.
     */
    private suspend fun scheduleArrivals(apiId: String): StopArrivals? {
        val now = clock()
        val cached = schedules[apiId]
        val usable = cached != null && now - cached.first < SCHEDULE_MAX_AGE_MILLIS &&
            cached.second.count { it.at.toEpochMilli() > now } >= SCHEDULE_MIN_LEFT
        if (!usable) {
            if (now < scheduleDownUntil.get()) return cached?.let { arrivalsFrom(apiId, it.second) }
            val fetched = scheduleGate.withPermit { remote.tramSchedule(apiId) }
            when (fetched) {
                is Outcome.Success -> {
                    scheduleDownUntil.set(0)
                    // El andén pedido se guarda aunque venga vacío (de noche), para no repetir.
                    (fetched.value + (apiId to fetched.value[apiId].orEmpty())).forEach { (id, list) -> schedules[id] = now to list }
                }
                is Outcome.Failure -> {
                    scheduleDownUntil.set(now + SCHEDULE_BACKOFF_MILLIS)
                    return cached?.let { arrivalsFrom(apiId, it.second) }
                }
            }
        }
        return schedules[apiId]?.let { arrivalsFrom(apiId, it.second) }
    }

    private fun arrivalsFrom(apiId: String, departures: List<TramSchedule.Departure>): StopArrivals =
        TramSchedule.arrivals(apiId, departures, Instant.ofEpochMilli(clock()))

    /** Todo el tranvía con el horario, o `null` si no hay ninguno o no pasa ninguno pronto. */
    private suspend fun scheduleBoard(ids: List<String>, live: List<StopArrivals>?): List<StopArrivals>? = coroutineScope {
        if (ids.isEmpty()) return@coroutineScope null
        val messages = live.orEmpty().associate { it.key.apiId to it.messages }
        val board = ids.map { id ->
            async { scheduleArrivals(id)?.let { it.copy(messages = messages[id].orEmpty()) } }
        }.awaitAll().filterNotNull()
        board.takeIf { list -> list.any { arrivals -> arrivals.arrivals.any { it.estimate.isWithin(SCHEDULE_SOON_MINUTES) } } }
    }

    private fun ArrivalEstimate.isWithin(minutes: Int) = when (this) {
        ArrivalEstimate.AtStop -> true
        is ArrivalEstimate.InMinutes -> this.minutes <= minutes
        is ArrivalEstimate.NoEstimate -> false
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

        /** El horario de Transitous se usa si pasa algún tranvía antes de tantos minutos. */
        const val SCHEDULE_SOON_MINUTES = 30

        /** Un horario leído vale media hora, si le quedan pasos. */
        const val SCHEDULE_MAX_AGE_MILLIS = 30 * 60_000L
        const val SCHEDULE_MIN_LEFT = 3

        const val SCHEDULE_BACKOFF_MILLIS = 2 * 60_000L
        const val SCHEDULE_PARALLEL = 4

        /** Más viejos que esto, los tiempos del tranvía dejan de enseñarse en mapa y listas. */
        const val BOARD_MAX_AGE_MILLIS = 2 * 60_000L
    }
}
