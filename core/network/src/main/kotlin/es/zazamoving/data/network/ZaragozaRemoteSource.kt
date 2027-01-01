package es.zazamoving.data.network

import es.zazamoving.core.DataError
import es.zazamoving.core.NoLiveTimesReason
import es.zazamoving.core.Outcome
import es.zazamoving.core.alerts.AvanzaAlertsParser
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.alerts.TramAlertsParser
import es.zazamoving.core.bus.LineRoute
import es.zazamoving.core.bus.LineRouteParser
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.zaragoza.AvanzaParser
import es.zazamoving.core.zaragoza.BiziGbfs
import es.zazamoving.core.zaragoza.Page
import es.zazamoving.core.zaragoza.TramSchedule
import es.zazamoving.core.zaragoza.ZaragozaEndpoints
import es.zazamoving.core.zaragoza.ZaragozaParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Pide los datos a la API de datos abiertos del Ayuntamiento, a la web de Avanza y a sus avisos. */
class ZaragozaRemoteSource(private val client: OkHttpClient) {

    /**
     * Bizi: primero el GBFS del operador (rápido y con los mismos ids); si
     * falla, el portal del Ayuntamiento. Si fallan los dos, el error del GBFS.
     */
    suspend fun biziStations(): Outcome<List<BiziStation>> {
        val gbfs = biziFromGbfs()
        if (gbfs is Outcome.Success) return gbfs
        val portal = allPages(ZaragozaEndpoints::biziStations, ZaragozaParser::parseBiziStations)
        return if (portal is Outcome.Success && portal.value.isNotEmpty()) portal else gbfs
    }

    /** La información fija de las estaciones (nombre y sitio) cambia poco: se pide cada pocas horas. */
    private var stationInformation: Pair<Long, String>? = null

    private suspend fun biziFromGbfs(): Outcome<List<BiziStation>> = coroutineScope {
        val cached = stationInformation?.takeIf { System.currentTimeMillis() - it.first < STATION_INFO_MILLIS }?.second
        val info = if (cached != null) null else async { client.getText(BiziGbfs.STATION_INFORMATION) }
        val status = client.getText(BiziGbfs.STATION_STATUS)
        val infoBody = cached ?: when (val fetched = info!!.await()) {
            is Outcome.Success -> fetched.value
            is Outcome.Failure -> return@coroutineScope fetched
        }
        val statusBody = when (status) {
            is Outcome.Success -> status.value
            is Outcome.Failure -> return@coroutineScope status
        }
        val parsed = withContext(Dispatchers.Default) { BiziGbfs.parse(infoBody, statusBody) }.logIfUnreadable(BiziGbfs.STATION_STATUS)
        if (parsed is Outcome.Success && cached == null) stationInformation = System.currentTimeMillis() to infoBody
        if (parsed is Outcome.Failure) stationInformation = null
        parsed
    }

    suspend fun busStops(): Outcome<List<BusStop>> =
        allPages(ZaragozaEndpoints::busStops, ZaragozaParser::parseBusStops)

    suspend fun tramStops(): Outcome<List<TramStop>> =
        allPages(ZaragozaEndpoints::tramStops, ZaragozaParser::parseTramStops)

    suspend fun busArrivals(apiId: String, timeoutMillis: Long = LIVE_TIMEOUT_MILLIS): Outcome<StopArrivals> =
        when (val body = client.getText(ZaragozaEndpoints.busStopArrivals(apiId), timeoutMillis = timeoutMillis)) {
            is Outcome.Success -> ZaragozaParser.parseBusArrivals(apiId, body.value).logIfUnreadable(ZaragozaEndpoints.busStopArrivals(apiId))
            // El portal contesta 400 con {"status":400,…} cuando no consigue hablar con Avanza.
            is Outcome.Failure -> (body.error as? DataError.ServerRefused)
                ?.takeIf { it.statusCode == 400 }
                ?.let { Outcome.Failure(DataError.UpstreamUnavailable("portal 400")) }
                ?: body
        }

    suspend fun tramArrivals(apiId: String): Outcome<StopArrivals> =
        when (val body = client.getText(ZaragozaEndpoints.tramStop(apiId), timeoutMillis = LIVE_TIMEOUT_MILLIS)) {
            is Outcome.Success -> ZaragozaParser.parseTramArrivals(apiId, body.value).logIfUnreadable(ZaragozaEndpoints.tramStop(apiId))
            is Outcome.Failure -> body
        }

    suspend fun avanzaArrivals(apiId: String, stopNumber: String): Outcome<StopArrivals> {
        val url = ZaragozaEndpoints.avanzaArrivals(stopNumber)
        return when (val bytes = client.getBytes(url, accept = "text/html", timeoutMillis = LIVE_TIMEOUT_MILLIS)) {
            is Outcome.Success -> AvanzaParser.parse(apiId, AvanzaParser.decode(bytes.value)).logIfUnreadable(url)
            // Avanza contesta 500 (con el cuerpo vacío) siempre que no tiene tiempos para ese poste.
            is Outcome.Failure -> if ((bytes.error as? DataError.ServerRefused)?.statusCode == 500) {
                Outcome.Failure(DataError.NoLiveTimes(NoLiveTimesReason.NOT_PUBLISHED))
            } else {
                bytes
            }
        }
    }

    /**
     * Horario de un andén del tranvía en Transitous (respaldo, sin tiempo
     * real), por andén: a veces trae también el de enfrente.
     */
    suspend fun tramSchedule(apiId: String): Outcome<Map<String, List<TramSchedule.Departure>>> {
        val url = TramSchedule.url(apiId, SCHEDULE_COUNT)
        return when (val body = client.getText(url, timeoutMillis = SCHEDULE_TIMEOUT_MILLIS)) {
            is Outcome.Success -> withContext(Dispatchers.Default) { TramSchedule.parse(body.value) }.logIfUnreadable(url)
            is Outcome.Failure -> body
        }
    }

    /** Tiempos de todas las paradas del tranvía en una sola petición (~4 KB). */
    suspend fun tramBoard(): Outcome<List<StopArrivals>> =
        when (val body = client.getText(ZaragozaEndpoints.tramStops(), timeoutMillis = LIVE_TIMEOUT_MILLIS)) {
            is Outcome.Success -> withContext(Dispatchers.Default) { ZaragozaParser.parseTramBoard(body.value) }.logIfUnreadable(ZaragozaEndpoints.tramStops())
            is Outcome.Failure -> body
        }

    /**
     * Recorrido de una línea en el portal, probando sus nombres posibles
     * ("Ci1"/"CI1", "501"/"501R1"); `null` si no tiene trazado.
     */
    suspend fun lineRoute(line: String): Outcome<LineRoute?> {
        var lastError: Outcome.Failure? = null
        for (id in LineRoute.apiIds(line)) {
            when (val body = client.getText(ZaragozaEndpoints.busLine(id), timeoutMillis = FEED_TIMEOUT_MILLIS)) {
                is Outcome.Success -> {
                    val parsed = withContext(Dispatchers.Default) { LineRouteParser.parse(body.value, line) }.logIfUnreadable(ZaragozaEndpoints.busLine(id))
                    if (parsed is Outcome.Failure || (parsed as Outcome.Success).value != null) return parsed
                }
                is Outcome.Failure -> lastError = body
            }
        }
        return lastError ?: Outcome.Success(null)
    }

    /** Desvíos y cortes de Avanza. El RSS tarda 10–15 s en llegar: sólo se pide en segundo plano. */
    suspend fun busAlerts(knownLines: Set<String>): Outcome<List<ServiceAlert>> =
        when (val body = client.getText(ZaragozaEndpoints.AVANZA_ALERTS, accept = "application/rss+xml", timeoutMillis = FEED_TIMEOUT_MILLIS)) {
            is Outcome.Success -> withContext(Dispatchers.Default) { AvanzaAlertsParser.parse(body.value, knownLines) }.logIfUnreadable(ZaragozaEndpoints.AVANZA_ALERTS)
            is Outcome.Failure -> body
        }

    /** Incidencias del tranvía: los mensajes de los paneles de todas las paradas, en una petición. */
    suspend fun tramAlerts(): Outcome<List<ServiceAlert>> =
        when (val body = client.getText(ZaragozaEndpoints.tramStops(), timeoutMillis = LIVE_TIMEOUT_MILLIS)) {
            is Outcome.Success -> withContext(Dispatchers.Default) { TramAlertsParser.parse(body.value) }.logIfUnreadable(ZaragozaEndpoints.tramStops())
            is Outcome.Failure -> body
        }

    /**
     * Recorre todas las páginas (el portal no da más de 500 filas por
     * petición). La primera dice cuántas hay; las demás se piden a la vez.
     */
    private suspend fun <T> allPages(url: (Int) -> String, parse: (String) -> Outcome<Page<T>>): Outcome<List<T>> {
        val first = when (val page = fetchPage(url(0), parse)) {
            is Outcome.Success -> page.value
            is Outcome.Failure -> return page
        }
        // El tamaño de página es lo que trajo la primera (el servidor puede dar menos de lo pedido).
        val step = first.rows
        val next = first.nextStart() ?: return Outcome.Success(first.items)
        val starts = (next until first.totalCount step step).take(MAX_PAGES - 1)
        val rest = coroutineScope { starts.map { start -> async { fetchPage(url(start), parse) } }.awaitAll() }
        rest.firstOrNull { it is Outcome.Failure }?.let { return it as Outcome.Failure }
        return Outcome.Success(first.items + rest.flatMap { (it as Outcome.Success).value.items })
    }

    private suspend fun <T> fetchPage(url: String, parse: (String) -> Outcome<Page<T>>): Outcome<Page<T>> =
        when (val text = client.getText(url)) {
            is Outcome.Success -> withContext(Dispatchers.Default) { parse(text.value) }.logIfUnreadable(url)
            is Outcome.Failure -> text
        }

    companion object {
        private const val MAX_PAGES = 20
        private const val STATION_INFO_MILLIS = 6 * 60 * 60 * 1000L

        /** Tiempos en directo: Avanza tarda ~1 s; si pasan 6, se reintenta en vez de esperar los 30 generales. */
        const val LIVE_TIMEOUT_MILLIS = 6_000L

        private const val FEED_TIMEOUT_MILLIS = 45_000L

        /** Pasos que se piden por andén (con los dos andenes mezclados, unos 40–80 min de horario). */
        private const val SCHEDULE_COUNT = 16

        private const val SCHEDULE_TIMEOUT_MILLIS = 10_000L
    }
}
