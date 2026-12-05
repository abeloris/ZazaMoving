package es.zazamoving.core.bus

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * Rutas en autobús urbano calculadas en el móvil, para cuando el planificador
 * externo no tiene horarios de Avanza (su GTFS caduca y tarda en renovarse).
 *
 * Funciona en dos pasos:
 * 1. [candidates]: con la [BusNetwork] busca viajes directos y con un
 *    transbordo entre los postes cercanos al origen y al destino. Sin red.
 * 2. [journeys]: les pone hora. Si se sale ahora, con los tiempos de llegada en
 *    directo de los postes de subida ([postesToAsk]); si no hay tiempo real
 *    (o se sale más tarde), con la frecuencia de la línea: se cuenta media
 *    frecuencia de espera y el tramo queda marcado como [Leg.estimated].
 *
 * El tiempo en el bus sale de la mediana del GTFS entre los dos postes.
 */
class BusPlanner(private val network: BusNetwork) {

    /** Un viaje sin horas todavía: uno o dos tramos de bus. */
    data class Candidate(val rides: List<Ride>, internal val cost: Int)

    /** Subir en `stops[board]` y bajar en `stops[alight]` de [pattern]. */
    data class Ride(val pattern: BusNetwork.Pattern, val board: Int, val alight: Int) {
        val boardStop: String get() = pattern.stops[board]
        val alightStop: String get() = pattern.stops[alight]
        val rideSeconds: Int get() = pattern.times[alight] - pattern.times[board]
    }

    private val byStop: Map<String, List<Pair<BusNetwork.Pattern, Int>>> by lazy {
        val map = HashMap<String, MutableList<Pair<BusNetwork.Pattern, Int>>>()
        network.patterns.forEach { p -> p.stops.forEachIndexed { i, s -> map.getOrPut(s) { mutableListOf() } += p to i } }
        map
    }

    /** Postes a menos de [TRANSFER_METERS] de cada poste, con los segundos andando. */
    private fun neighbours(stop: String, speed: Double): List<Pair<String, Int>> {
        val origin = network.stops[stop] ?: return emptyList()
        return transferIndex.getOrPut(stop) {
            network.stops.values
                .map { it.number to origin.position.distanceTo(it.position) }
                .filter { it.second <= TRANSFER_METERS }
                .map { it.first to it.second }
        }.map { (number, meters) -> number to walkSeconds(meters, speed) }
    }

    private val transferIndex = ConcurrentHashMap<String, List<Pair<String, Double>>>()

    fun candidates(from: Coordinates, to: Coordinates, walkSpeed: Double = DEFAULT_SPEED): List<Candidate> {
        val access = nearby(from, walkSpeed)
        val egress = nearby(to, walkSpeed)
        if (access.isEmpty() || egress.isEmpty()) return emptyList()

        // El mejor viaje directo de cada línea (sus variantes compiten entre sí).
        val direct = HashMap<String, Candidate>()
        // Para cada recorrido, la mejor forma de llegar a cada poste suyo (andando + bus).
        val reach = HashMap<BusNetwork.Pattern, IntArray>()
        val reachBoard = HashMap<BusNetwork.Pattern, IntArray>()
        for (p in network.patterns) {
            val best = IntArray(p.stops.size) { Int.MAX_VALUE }
            val boardAt = IntArray(p.stops.size) { -1 }
            var bestStart = Int.MAX_VALUE // min(andar_i - t_i) de los postes ya vistos
            var bestStartIndex = -1
            for (k in p.stops.indices) {
                if (bestStartIndex >= 0) {
                    best[k] = bestStart + p.times[k]
                    boardAt[k] = bestStartIndex
                }
                val walk = access[p.stops[k]]
                if (walk != null && walk - p.times[k] < bestStart) {
                    bestStart = walk - p.times[k]
                    bestStartIndex = k
                }
            }
            if (bestStartIndex < 0) continue
            reach[p] = best
            reachBoard[p] = boardAt
            for (k in p.stops.indices) {
                val out = egress[p.stops[k]] ?: continue
                if (boardAt[k] < 0) continue
                val cost = best[k] + out + headwayPenalty(p)
                val current = direct[p.line]
                if (current == null || cost < current.cost) direct[p.line] = Candidate(listOf(Ride(p, boardAt[k], k)), cost)
            }
        }

        // Para cada recorrido que llega al destino, lo mejor desde cada poste suyo hasta el final.
        val toEnd = HashMap<BusNetwork.Pattern, Pair<IntArray, IntArray>>()
        for (p in network.patterns) {
            val cost = IntArray(p.stops.size) { Int.MAX_VALUE }
            val alightAt = IntArray(p.stops.size) { -1 }
            var bestEnd = Int.MAX_VALUE // min(t_j + salir_j) de los postes de después
            var bestEndIndex = -1
            for (m in p.stops.indices.reversed()) {
                if (bestEndIndex >= 0) {
                    cost[m] = bestEnd - p.times[m]
                    alightAt[m] = bestEndIndex
                }
                val out = egress[p.stops[m]]
                if (out != null && p.times[m] + out < bestEnd) {
                    bestEnd = p.times[m] + out
                    bestEndIndex = m
                }
            }
            if (bestEndIndex >= 0) toEnd[p] = cost to alightAt
        }

        val transfers = HashMap<Pair<String, String>, Candidate>()
        for ((p1, best) in reach) {
            val boardAt = reachBoard.getValue(p1)
            for (k in p1.stops.indices) {
                if (boardAt[k] < 0) continue
                for ((m, walk) in neighbours(p1.stops[k], walkSpeed)) {
                    for ((p2, mIndex) in byStop[m].orEmpty()) {
                        if (p2.line == p1.line) continue
                        val (cost, alightAt) = toEnd[p2] ?: continue
                        if (alightAt[mIndex] < 0) continue
                        val total = best[k] + walk + MIN_TRANSFER_SECONDS + cost[mIndex] +
                            headwayPenalty(p1) + headwayPenalty(p2) + TRANSFER_PENALTY_SECONDS
                        val key = p1.line to p2.line
                        val current = transfers[key]
                        if (current == null || total < current.cost) {
                            transfers[key] = Candidate(listOf(Ride(p1, boardAt[k], k), Ride(p2, mIndex, alightAt[mIndex])), total)
                        }
                    }
                }
            }
        }

        // Si andando se llega antes, el bus no tiene sentido.
        val walkOnly = walkSeconds(from.distanceTo(to), walkSpeed)
        val directs = direct.values.filter { it.cost < walkOnly }.sortedBy { it.cost }.take(MAX_DIRECT)
        val bestDirect = directs.firstOrNull()?.cost ?: Int.MAX_VALUE
        val withTransfer = transfers.values
            .filter { it.cost < walkOnly && it.cost < bestDirect - TRANSFER_MUST_SAVE_SECONDS }
            .sortedBy { it.cost }.take(MAX_TRANSFER)
        return directs + withTransfer
    }

    /** Postes a los que hay que pedir el tiempo real: donde se sube a cada bus. */
    fun postesToAsk(candidates: List<Candidate>): Set<String> =
        candidates.flatMap { c -> c.rides.map { it.boardStop } }.distinct().take(MAX_LIVE_POSTES).toSet()

    /**
     * Pone hora a los [candidates]. [live]: llegadas en directo por número de
     * poste (sólo si se sale ahora; vacío si no). [departureMillis] es la hora
     * a la que se quiere salir.
     */
    fun journeys(
        from: Coordinates,
        to: Coordinates,
        candidates: List<Candidate>,
        departureMillis: Long,
        nowMillis: Long,
        live: Map<String, List<Arrival>>,
        walkSpeed: Double = DEFAULT_SPEED,
    ): List<Journey> = candidates.mapNotNull { timed(from, to, it, departureMillis, nowMillis, live, walkSpeed) }

    private fun timed(
        from: Coordinates,
        to: Coordinates,
        candidate: Candidate,
        departureMillis: Long,
        nowMillis: Long,
        live: Map<String, List<Arrival>>,
        speed: Double,
    ): Journey? {
        val legs = mutableListOf<Leg>()
        var position = from
        var clock = departureMillis
        for (ride in candidate.rides) {
            val board = stop(ride.boardStop)
            val walkMillis = walkSeconds(position.distanceTo(board.position), speed) * 1000L
            val atStop = clock + walkMillis + if (legs.isEmpty()) 0 else MIN_TRANSFER_SECONDS * 1000L
            val (busMillis, realTime) = nextBus(ride, atStop, nowMillis, live[ride.boardStop]) ?: return null
            val leaveMillis = busMillis - walkMillis
            if (walkMillis >= 30_000) {
                // Al principio se sale justo a tiempo; en un transbordo se anda nada más bajar.
                val walkStart = if (legs.isEmpty()) leaveMillis else clock
                legs += walk(position, board.position, board.name, walkStart, walkStart + walkMillis)
            }
            val alight = stop(ride.alightStop)
            val endMillis = busMillis + ride.rideSeconds * 1000L
            legs += Leg(
                mode = LegMode.BUS,
                from = LegPlace(board.name, board.position),
                to = LegPlace(alight.name, alight.position),
                startMillis = busMillis,
                endMillis = endMillis,
                distanceMeters = null,
                line = ride.pattern.line,
                headsign = ride.pattern.headsign,
                intermediateStops = ride.alight - ride.board - 1,
                realTime = realTime,
                shape = ride.pattern.shapeBetween(ride.board, ride.alight),
                estimated = !realTime,
                stops = (ride.board + 1 until ride.alight).mapNotNull { index ->
                    network.stops[ride.pattern.stops[index]]?.let { LegPlace(it.name, it.position) }
                },
            )
            position = alight.position
            clock = endMillis
        }
        val outMillis = walkSeconds(position.distanceTo(to), speed) * 1000L
        if (outMillis >= 30_000) legs += walk(position, to, "", clock, clock + outMillis)
        return Journey(legs)
    }

    /**
     * Cuándo pasa el bus de [ride] por su poste de subida a partir de [atStopMillis].
     * Devuelve la hora y si sale del tiempo real; null si la línea no circula.
     */
    private fun nextBus(ride: Ride, atStopMillis: Long, nowMillis: Long, arrivals: List<Arrival>?): Pair<Long, Boolean>? {
        val liveWindow = atStopMillis - nowMillis <= LIVE_HORIZON_MILLIS
        if (liveWindow && arrivals != null) {
            val times = matching(ride.pattern, arrivals).mapNotNull { arrival ->
                when (val e = arrival.estimate) {
                    ArrivalEstimate.AtStop -> nowMillis
                    is ArrivalEstimate.InMinutes -> nowMillis + e.minutes * 60_000L
                    is ArrivalEstimate.NoEstimate -> null
                }
            }.sorted()
            times.firstOrNull { it >= atStopMillis }?.let { return it to true }
            // Los dos buses que anuncia ya se han ido cuando llegues: el siguiente, por frecuencia.
            times.lastOrNull()?.let { last ->
                val headway = headwayAt(ride, last)
                if (headway > 0) {
                    var t = last
                    while (t < atStopMillis) t += headway * 60_000L
                    return t to false
                }
            }
        }
        val headway = headwayAt(ride, atStopMillis)
        if (headway <= 0) return null
        return atStopMillis + headway * 30_000L to false
    }

    /** Las llegadas de la línea en el sentido del recorrido. */
    private fun matching(pattern: BusNetwork.Pattern, arrivals: List<Arrival>): List<Arrival> {
        val sameLine = arrivals.filter { it.line.equals(pattern.line, ignoreCase = true) }
        if (sameLine.size <= 1) return sameLine
        val target = words(pattern.headsign)
        val byDestination = sameLine.filter { words(it.destination).any { w -> w in target } }
        return byDestination.ifEmpty { sameLine }
    }

    /**
     * Frecuencia del recorrido para un bus que pasa por el poste de subida a
     * [millis]. Las frecuencias son por hora de salida de cabecera, así que se
     * descuenta lo que tarda hasta el poste. De madrugada mira también las
     * horas 24–27 del día anterior (los búhos).
     */
    private fun headwayAt(ride: Ride, millis: Long): Int {
        val pattern = ride.pattern
        val local = Instant.ofEpochMilli(millis - pattern.times[ride.board] * 1000L).atZone(ZONE)
        val today = pattern.headwayMinutes(BusNetwork.DayType.of(local.toLocalDate()), local.hour)
        if (today > 0) return today
        if (local.hour < 4) {
            val yesterday = local.toLocalDate().minusDays(1)
            return pattern.headwayMinutes(BusNetwork.DayType.of(yesterday), local.hour + 24)
        }
        return 0
    }

    private fun stop(number: String) = network.stops.getValue(number)

    private fun nearby(point: Coordinates, speed: Double): Map<String, Int> =
        network.stops.values
            .map { it.number to point.distanceTo(it.position) }
            .filter { it.second <= ACCESS_METERS }
            .associate { it.first to walkSeconds(it.second, speed) }

    /** Las frecuencias largas cuentan como espera al comparar candidatos. */
    private fun headwayPenalty(pattern: BusNetwork.Pattern): Int {
        val typical = BusNetwork.DayType.entries.flatMap { d -> (7..21).map { pattern.headwayMinutes(d, it) } }.filter { it > 0 }
        return if (typical.isEmpty()) 30 * 60 else typical.sorted()[typical.size / 2] * 30
    }

    private fun walk(from: Coordinates, to: Coordinates, name: String, start: Long, end: Long): Leg {
        val meters = from.distanceTo(to) * DETOUR
        return Leg(
            mode = LegMode.WALK,
            from = LegPlace("", from),
            to = LegPlace(name, to),
            startMillis = start,
            endMillis = end,
            distanceMeters = meters,
            line = null,
            headsign = null,
            intermediateStops = 0,
            realTime = false,
            shape = listOf(from, to),
        )
    }

    private fun walkSeconds(meters: Double, speed: Double): Int = (meters * DETOUR / speed).toInt()

    private fun words(text: String): Set<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 }
            .toSet()

    companion object {
        /** Velocidad a pie por defecto, como la de Transitous. */
        const val DEFAULT_SPEED = WalkingPace.DEFAULT_METERS_PER_SECOND

        /** Hasta dónde se anda a un poste. */
        const val ACCESS_METERS = 650.0

        /** Hasta dónde se anda en un transbordo. */
        const val TRANSFER_METERS = 200.0

        /** Las calles no van en línea recta. */
        private const val DETOUR = 1.25

        private const val MIN_TRANSFER_SECONDS = 60
        private const val TRANSFER_PENALTY_SECONDS = 5 * 60
        private const val TRANSFER_MUST_SAVE_SECONDS = 5 * 60
        private const val MAX_DIRECT = 4
        private const val MAX_TRANSFER = 2

        /** Postes a los que se pregunta como mucho por búsqueda (los de los mejores candidatos). */
        private const val MAX_LIVE_POSTES = 10

        /** Más allá de esto el tiempo real ya no dice nada: Avanza sólo anuncia dos buses. */
        private const val LIVE_HORIZON_MILLIS = 45 * 60_000L

        val ZONE: ZoneId = ZoneId.of("Europe/Madrid")
    }
}
