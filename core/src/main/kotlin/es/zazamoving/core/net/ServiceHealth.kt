package es.zazamoving.core.net

/**
 * Los servicios externos que consulta la app, agrupados como los ve quien la
 * usa (no por servidor: el portal del Ayuntamiento sirve varios). Se usan en
 * el panel de diagnóstico de conexión de ajustes.
 */
enum class Service(val host: String) {
    BIZI_GBFS("zaragoza.publicbikesystem.net"),
    PORTAL_BIZI("www.zaragoza.es"),
    PORTAL_BUS_STOPS("www.zaragoza.es"),
    PORTAL_BUS_TIMES("www.zaragoza.es"),
    PORTAL_BUS_LINES("www.zaragoza.es"),
    PORTAL_TRAM("www.zaragoza.es"),
    AVANZA_TIMES("zaragoza-pasobus.avanzagrupo.com"),
    AVANZA_ALERTS("zaragoza.avanzagrupo.com"),
    TRANSITOUS("api.transitous.org"),
    PHOTON("photon.komoot.io"),
    NOMINATIM("nominatim.openstreetmap.org"),
    GITHUB("api.github.com"),
    OTHER(""),
    ;

    companion object {
        /** A qué servicio pertenece una URL (por servidor y ruta). */
        fun of(url: String): Service {
            val noScheme = url.substringAfter("://")
            val host = noScheme.substringBefore('/').substringBefore('?').lowercase()
            val path = noScheme.substringAfter('/', "").substringBefore('?')
            return when (host) {
                BIZI_GBFS.host -> BIZI_GBFS
                AVANZA_TIMES.host -> AVANZA_TIMES
                AVANZA_ALERTS.host -> AVANZA_ALERTS
                TRANSITOUS.host -> TRANSITOUS
                PHOTON.host -> PHOTON
                NOMINATIM.host -> NOMINATIM
                GITHUB.host -> GITHUB
                "www.zaragoza.es", "zaragoza.es" -> when {
                    "estacion-bicicleta" in path -> PORTAL_BIZI
                    "parada-tranvia" in path -> PORTAL_TRAM
                    "linea-autobus" in path -> PORTAL_BUS_LINES
                    "poste-autobus/" in path -> PORTAL_BUS_TIMES
                    "poste-autobus" in path -> PORTAL_BUS_STOPS
                    else -> OTHER
                }
                else -> OTHER
            }
        }
    }
}

/** Resultado de una petición, en lo que le importa al diagnóstico. */
sealed interface CallResult {
    data class Ok(val statusCode: Int, val bytes: Long) : CallResult

    /** El servidor contestó con un código de error. */
    data class HttpError(val statusCode: Int) : CallResult

    /** Contestó 200 pero sin cuerpo (lo que hace el portal cuando se le cae el origen). */
    data object Empty : CallResult

    /**
     * Código de error que en ese servicio significa "no hay datos", no un
     * fallo: Avanza contesta 500 en los postes sin tiempos a esa hora.
     */
    data class NoData(val statusCode: Int) : CallResult

    data object Timeout : CallResult

    /** Sin red, DNS o conexión cortada. [detail] es el tipo de excepción. */
    data class NetworkError(val detail: String) : CallResult

    /** Llegó, pero no se pudo leer (JSON o HTML inesperado). */
    data class Unreadable(val detail: String) : CallResult

    val isFailure: Boolean get() = this !is Ok && this !is NoData
}

/** Una petición registrada. */
data class CallRecord(
    val service: Service,
    /** Ruta sin servidor ni parámetros, para no llenar el panel de ids. */
    val endpoint: String,
    val result: CallResult,
    val durationMillis: Long,
    val atMillis: Long,
)

/** Resumen de un servicio. */
data class ServiceStats(
    val service: Service,
    val calls: Int = 0,
    val failures: Int = 0,
    /** Fallos seguidos desde el último acierto. */
    val consecutiveFailures: Int = 0,
    val last: CallRecord? = null,
    val lastSuccessMillis: Long? = null,
    val lastFailure: CallRecord? = null,
    /** Duraciones de las últimas peticiones (para la media y el máximo). */
    val recentDurations: List<Long> = emptyList(),
) {
    val averageMillis: Long? get() = recentDurations.takeIf { it.isNotEmpty() }?.average()?.toLong()

    val status: HealthStatus
        get() = when {
            calls == 0 -> HealthStatus.UNUSED
            consecutiveFailures == 0 -> HealthStatus.OK
            consecutiveFailures >= FAILING_AFTER || lastSuccessMillis == null -> HealthStatus.FAILING
            else -> HealthStatus.DEGRADED
        }

    internal fun plus(record: CallRecord): ServiceStats {
        val failed = record.result.isFailure
        return copy(
            calls = calls + 1,
            failures = failures + if (failed) 1 else 0,
            consecutiveFailures = if (failed) consecutiveFailures + 1 else 0,
            last = record,
            lastSuccessMillis = if (failed) lastSuccessMillis else record.atMillis,
            lastFailure = if (failed) record else lastFailure,
            recentDurations = (recentDurations + record.durationMillis).takeLast(RECENT),
        )
    }

    companion object {
        const val FAILING_AFTER = 2
        private const val RECENT = 20
    }
}

enum class HealthStatus { UNUSED, OK, DEGRADED, FAILING }

/**
 * Lleva la cuenta de las peticiones por servicio. Sin dependencias de
 * Android: la capa de red le pasa cada resultado y la interfaz se suscribe.
 */
class ServiceHealth(private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var stats: Map<Service, ServiceStats> = emptyMap()
    private val listeners = mutableListOf<(Map<Service, ServiceStats>) -> Unit>()

    fun snapshot(): Map<Service, ServiceStats> = synchronized(lock) { stats }

    fun record(url: String, result: CallResult, durationMillis: Long) {
        val service = Service.of(url)
        val normalised = if (service == Service.AVANZA_TIMES && result == CallResult.HttpError(500)) CallResult.NoData(500) else result
        val record = CallRecord(service, endpointOf(url), normalised, durationMillis, clock())
        val updated = synchronized(lock) {
            val current = stats[service] ?: ServiceStats(service)
            stats = stats + (service to current.plus(record))
            stats
        }
        notify(updated)
    }

    /**
     * Una respuesta que llegó bien por red pero no se pudo leer: corrige el
     * último registro de ese servicio (era un acierto) a fallo.
     */
    fun markUnreadable(url: String, detail: String) {
        val service = Service.of(url)
        val updated = synchronized(lock) {
            val current = stats[service] ?: return
            val last = current.last ?: return
            if (last.result !is CallResult.Ok) return
            val fixed = last.copy(result = CallResult.Unreadable(detail))
            stats = stats + (
                service to current.copy(
                    failures = current.failures + 1,
                    consecutiveFailures = current.consecutiveFailures + 1,
                    last = fixed,
                    lastFailure = fixed,
                    lastSuccessMillis = if (current.consecutiveFailures == 0) current.lastSuccessBefore(last) else current.lastSuccessMillis,
                )
            )
            stats
        }
        notify(updated)
    }

    fun reset() {
        synchronized(lock) { stats = emptyMap() }
        notify(emptyMap())
    }

    fun addListener(listener: (Map<Service, ServiceStats>) -> Unit) {
        synchronized(lock) { listeners += listener }
        listener(snapshot())
    }

    private fun notify(value: Map<Service, ServiceStats>) {
        val current = synchronized(lock) { listeners.toList() }
        current.forEach { it(value) }
    }

    /** Sin historial de aciertos anteriores, se pierde el dato: mejor null que una hora falsa. */
    private fun ServiceStats.lastSuccessBefore(record: CallRecord): Long? =
        lastSuccessMillis?.takeIf { it != record.atMillis }

    companion object {
        /** `https://host/a/b/tuzsa-688.json?rows=1` → `/a/b/tuzsa-688.json`. */
        fun endpointOf(url: String): String =
            "/" + url.substringAfter("://").substringAfter('/', "").substringBefore('?')
    }
}

/**
 * Lo que nota quien usa la app, con las fuentes que lo dan. Una función sólo
 * está caída si fallan todas sus fuentes: con el portal de Bizi caído pero el
 * GBFS bien, las Bizi funcionan, y no hay por qué alarmar.
 */
enum class Feature(val services: List<Service>) {
    BIZI(listOf(Service.BIZI_GBFS, Service.PORTAL_BIZI)),
    BUS_TIMES(listOf(Service.AVANZA_TIMES, Service.PORTAL_BUS_TIMES)),
    TRAM(listOf(Service.PORTAL_TRAM)),
    BUS_STOPS(listOf(Service.PORTAL_BUS_STOPS)),
    BUS_LINES(listOf(Service.PORTAL_BUS_LINES)),
    BUS_ALERTS(listOf(Service.AVANZA_ALERTS)),
    ROUTES(listOf(Service.TRANSITOUS)),
    SEARCH(listOf(Service.PHOTON)),
    PLACE_INFO(listOf(Service.NOMINATIM)),
}

/** Resumen para quien no es técnico: qué va, qué no y si parece cosa de su conexión. */
data class FeatureSummary(
    val working: List<Feature>,
    val down: List<Feature>,
    /** Todo lo que falla es de red (sin conexión o sin respuesta): el problema está en el móvil. */
    val looksLikeOwnConnection: Boolean,
) {
    companion object {
        fun of(stats: Map<Service, ServiceStats>): FeatureSummary {
            val working = mutableListOf<Feature>()
            val down = mutableListOf<Feature>()
            Feature.entries.forEach { feature ->
                val used = feature.services.mapNotNull { stats[it] }.filter { it.status != HealthStatus.UNUSED }
                when {
                    used.isEmpty() -> Unit
                    used.any { it.status == HealthStatus.OK || it.status == HealthStatus.DEGRADED } -> working += feature
                    else -> down += feature
                }
            }
            val failures = stats.values.filter { it.status == HealthStatus.FAILING }.mapNotNull { it.last?.result }
            val ownConnection = failures.isNotEmpty() && working.isEmpty() &&
                failures.all { it is CallResult.NetworkError || it == CallResult.Timeout }
            return FeatureSummary(working, down, ownConnection)
        }
    }
}
