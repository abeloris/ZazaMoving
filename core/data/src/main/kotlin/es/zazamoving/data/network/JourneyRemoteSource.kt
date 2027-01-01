package es.zazamoving.data.network

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.bike.BikeRouter
import es.zazamoving.core.bus.BusNetwork
import es.zazamoving.core.bus.BusPlanner
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.Photon
import es.zazamoving.core.geocode.PlaceResult
import es.zazamoving.core.geocode.Pois
import es.zazamoving.core.journey.BikeLanes
import es.zazamoving.core.journey.BiziCheck
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.JourneyRanking
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.Motis
import es.zazamoving.core.journey.PlanOptions
import es.zazamoving.core.journey.WalkShapes
import es.zazamoving.core.streets.StreetGraph
import es.zazamoving.core.streets.StreetRoute
import es.zazamoving.core.streets.WalkRouter
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.core.zaragoza.ZaragozaEndpoints
import es.zazamoving.data.ArrivalsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/** Rutas (Transitous y el planificador de bus propio) y búsqueda de direcciones (Photon). */
class JourneyRemoteSource(
    private val client: OkHttpClient,
    private val busNetwork: suspend () -> BusNetwork?,
    /** Las calles para las rutas a pie y en bici del móvil (null si no se pudo cargar la red). */
    private val streets: suspend () -> StreetGraph?,
    private val arrivals: ArrivalsRepository,
    /** Bicis y anclajes de ahora, para no salir de una estación vacía (null si no hay datos recientes). */
    private val biziStations: suspend () -> List<BiziStation>?,
) {

    /**
     * Lo que se lleva encontrado de una búsqueda. [finished]: ya han contestado
     * todas las fuentes. [error]: sólo al final, si no hay nada que enseñar.
     */
    data class PlanUpdate(val journeys: List<Journey>, val finished: Boolean, val error: DataError?)

    /**
     * Pide a la vez a Transitous (transporte público, sólo tranvía y Bizi) y calcula el
     * bus urbano en el móvil. Emite con cada fuente que contesta; sólo es error si
     * falla Transitous entero y el bus no encuentra nada.
     */
    fun plan(from: Coordinates, to: Coordinates, departureMillis: Long?, options: PlanOptions): Flow<PlanUpdate> = channelFlow {
        val lock = Mutex()
        val found = mutableListOf<List<Journey>>()
        var ours: List<Journey> = emptyList()
        var firstError: DataError? = null
        var pending = Motis.Query.entries.size + 1
        val stations = async { biziStations() }

        suspend fun publish() {
            // Si Transitous ya tiene horarios de Avanza, sus viajes mandan: se quitan los nuestros con las mismas líneas.
            val known = found.flatten().map { busLines(it) }.filter { it.isNotEmpty() }.toSet()
            val merged = JourneyRanking.merge(ours.filter { busLines(it) !in known }, *found.toTypedArray())
            val finished = pending == 0
            send(PlanUpdate(merged, finished, if (finished && merged.isEmpty() && found.isEmpty()) firstError else null))
        }

        Motis.Query.entries.forEach { query ->
            launch {
                val fetched = fetchPlan(Motis.planUrl(from, to, departureMillis, query, options))
                // Las estaciones Bizi, con las bicis de ahora; los tramos en Bizi, por carril bici
                // antes de enseñarlos: la duración de la lista ya es la buena.
                val result = if (fetched is Outcome.Success) {
                    val speed = options.pace.metersPerSecond ?: BusPlanner.DEFAULT_SPEED
                    val live = if (fetched.value.any { it.usesBizi }) stations.await() else null
                    val now = System.currentTimeMillis()
                    Outcome.Success(fetched.value.mapNotNull { journey ->
                        val checked = if (live == null) {
                            BiziCheck.Checked(journey, emptySet())
                        } else {
                            BiziCheck.check(journey, live, speed, now) ?: return@mapNotNull null
                        }
                        // Una bici que sale de otra estación se traza por las calles aunque no se prefiera el carril bici.
                        val bikes = preferBikeLanes(checked.journey, only = if (options.preferBikeLanes) null else checked.changedBikeLegs)
                        shapeWalks(bikes, speed)
                    })
                } else {
                    fetched
                }
                lock.withLock {
                    pending--
                    when (result) {
                        is Outcome.Success -> found += result.value
                        is Outcome.Failure -> if (firstError == null) firstError = result.error
                    }
                    publish()
                }
            }
        }
        launch {
            val bus = planBus(from, to, departureMillis, options)
            lock.withLock {
                pending--
                ours = bus
                publish()
            }
        }
    }

    private fun busLines(journey: Journey) = journey.legs.filter { it.mode == LegMode.BUS }.map { it.line }

    @Volatile
    private var planner: BusPlanner? = null

    /**
     * Rutas de bus urbano con la red de los assets y el tiempo real de los postes
     * de subida (sólo si se sale ahora o en un rato: más tarde el tiempo real
     * no dice nada y se usa la frecuencia). Nunca falla: sin red, lista vacía.
     */
    private suspend fun planBus(from: Coordinates, to: Coordinates, departureMillis: Long?, options: PlanOptions): List<Journey> {
        val planner = planner ?: busNetwork()?.let { BusPlanner(it) }?.also { planner = it } ?: return emptyList()
        val speed = options.pace.metersPerSecond ?: BusPlanner.DEFAULT_SPEED
        val candidates = withContext(Dispatchers.Default) { planner.candidates(from, to, speed) }
        if (candidates.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val departure = departureMillis ?: now
        val live = if (departure - now <= LIVE_WINDOW_MILLIS) liveArrivals(planner.postesToAsk(candidates)) else emptyMap()
        val journeys = withContext(Dispatchers.Default) { planner.journeys(from, to, candidates, departure, now, live, speed) }
        return journeys.map { shapeWalks(it, speed) }
    }

    /**
     * Tiempos de llegada de varios postes a la vez; los que no contestan a
     * tiempo se quedan fuera. Lo leído vale [LIVE_CACHE_MILLIS]: cambiar el
     * destino o dar la vuelta al viaje no vuelve a preguntar.
     */
    private suspend fun liveArrivals(postes: Set<String>): Map<String, List<Arrival>> = coroutineScope {
        val now = System.currentTimeMillis()
        postes.map { number ->
            async {
                synchronized(liveCache) { liveCache[number] }?.takeIf { now - it.first < LIVE_CACHE_MILLIS }?.let {
                    return@async number to it.second
                }
                val stop = BusStop(StopKey(TransportMode.BUS, "tuzsa-$number"), number, "", Coordinates(0.0, 0.0), emptyList())
                val outcome = withTimeoutOrNull(LIVE_TIMEOUT_MILLIS) { arrivals.arrivals(stop) }
                (outcome as? Outcome.Success)?.let {
                    synchronized(liveCache) { liveCache[number] = now to it.value.arrivals }
                    number to it.value.arrivals
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    private val liveCache = HashMap<String, Pair<Long, List<Arrival>>>()

    /**
     * Al abrir la pantalla de rutas: carga la red de bus y abre las conexiones,
     * para que la primera búsqueda no pague la lectura del fichero ni el saludo TLS.
     */
    suspend fun warmUpRoutes() = coroutineScope {
        launch { if (planner == null) busNetwork()?.let { BusPlanner(it) }?.also { planner = it } }
        launch { client.head(Motis.WARM_UP_URL) }
        launch { client.head(ZaragozaEndpoints.avanzaArrivals("1")) }
    }

    // --- Rutas por las calles en el móvil (core/streets): a pie y en bici ---

    @Volatile
    private var routers: Pair<BikeRouter, WalkRouter>? = null

    private suspend fun routers(): Pair<BikeRouter, WalkRouter>? =
        routers ?: streets()?.let { BikeRouter(it) to WalkRouter(it) }?.also { routers = it }

    /** Tramos ya calculados (de punto a punto), para no repetirlos al llegar cada fuente. */
    private val routeCache = object : LinkedHashMap<String, StreetRoute?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreetRoute?>?) = size > ROUTE_CACHE_SIZE
    }

    private fun cached(key: String, compute: () -> StreetRoute?): StreetRoute? {
        synchronized(routeCache) { if (routeCache.containsKey(key)) return routeCache[key] }
        return compute().also { synchronized(routeCache) { routeCache[key] = it } }
    }

    /**
     * [journey] con sus tramos en Bizi por carril bici. Los que no se puedan
     * (punto lejos de una vía, o no compensa) se quedan como estaban. Con [only], sólo esos tramos.
     */
    suspend fun preferBikeLanes(journey: Journey, only: Set<Int>? = null): Journey {
        val legs = BikeLanes.legsToImprove(journey).filter { only == null || it in only }.ifEmpty { return journey }
        val (bike, _) = routers() ?: return journey
        return withContext(Dispatchers.Default) {
            legs.fold(journey) { result, index ->
                val leg = result.legs[index]
                val route = cached("bike ${leg.from.position}>${leg.to.position}") { bike.route(leg.from.position, leg.to.position) }
                route?.let { BikeLanes.apply(result, index, it) } ?: result
            }
        }
    }

    /** Los tramos a pie sin trazado, por las calles en vez de en línea recta (ver [WalkShapes]). */
    private suspend fun shapeWalks(journey: Journey, metersPerSecond: Double): Journey {
        val legs = WalkShapes.legsToShape(journey).ifEmpty { return journey }
        val (_, walk) = routers() ?: return journey
        return withContext(Dispatchers.Default) {
            legs.fold(journey) { result, index ->
                val leg = result.legs[index]
                val route = cached("walk ${leg.from.position}>${leg.to.position}") { walk.route(leg.from.position, leg.to.position, metersPerSecond) }
                route?.let { WalkShapes.apply(result, index, it) } ?: result
            }
        }
    }

    /** El JSON de un plan pesa ~200 kB con las geometrías: se lee fuera del hilo principal. */
    private suspend fun fetchPlan(url: String): Outcome<List<Journey>> = when (val body = client.getText(url)) {
        is Outcome.Success -> withContext(Dispatchers.Default) { Motis.parsePlan(body.value) }.logIfUnreadable(url)
        is Outcome.Failure -> body
    }

    /** Respuestas recientes, para que borrar una letra o repetir una búsqueda no vuelva a la red. */
    private val placeCache = object : LinkedHashMap<String, List<PlaceResult>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PlaceResult>>?) = size > PLACE_CACHE_SIZE
    }

    fun cachedPlaces(query: String): List<PlaceResult>? = synchronized(placeCache) { placeCache[cacheKey(query)] }

    suspend fun searchPlaces(query: String, near: Coordinates): Outcome<List<PlaceResult>> {
        cachedPlaces(query)?.let { return Outcome.Success(it) }
        val outcome = when (val body = client.getText(Photon.searchUrl(query, near))) {
            is Outcome.Success -> Photon.parse(body.value).logIfUnreadable(Photon.searchUrl(query, near))
            is Outcome.Failure -> body
        }
        if (outcome is Outcome.Success) synchronized(placeCache) { placeCache[cacheKey(query)] = outcome.value }
        return outcome
    }

    /** Más resultados al pulsar "Buscar": Nominatim (OSM), que encuentra cosas que Photon ordena mal. */
    suspend fun searchMore(query: String): List<PlaceResult> {
        val url = Pois.searchUrl(query)
        return when (val body = client.getText(url)) {
            is Outcome.Success -> (Pois.parseSearch(body.value).logIfUnreadable(url) as? Outcome.Success)?.value.orEmpty()
            is Outcome.Failure -> emptyList()
        }
    }

    /** Nombre del sitio más cercano a [position], o null si Photon no sabe o no contesta. */
    suspend fun nameOf(position: Coordinates): PlaceResult? = when (val body = client.getText(Photon.reverseUrl(position))) {
        is Outcome.Success -> (Photon.parse(body.value) as? Outcome.Success)?.value?.firstOrNull()
        is Outcome.Failure -> null
    }

    /** Abre la conexión con Photon al abrir el buscador, para que la primera búsqueda no espere al saludo TLS. */
    suspend fun warmUpPlaces() = client.head(Photon.WARM_UP_URL)

    private fun cacheKey(query: String) = query.trim().lowercase()

    private companion object {
        const val PLACE_CACHE_SIZE = 60

        /** Hasta cuánto en el futuro se usa el tiempo real para el bus. */
        const val LIVE_WINDOW_MILLIS = 15 * 60_000L

        const val LIVE_TIMEOUT_MILLIS = 4_000L

        const val LIVE_CACHE_MILLIS = 45_000L

        const val ROUTE_CACHE_SIZE = 128
    }
}
