package es.zazamoving.core.zaragoza

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.ArrivalSource
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDateTime

/**
 * Una página de un listado paginado. [rows] es cuántas filas trajo el
 * servidor, contando las que se descartan al leer (sin id o sin posición).
 */
data class Page<T>(val items: List<T>, val start: Int, val totalCount: Int, val rows: Int = items.size) {
    /** Índice de la siguiente página, o `null` si ésta era la última. */
    fun nextStart(): Int? {
        val next = start + rows
        return if (rows > 0 && next < totalCount) next else null
    }
}

/**
 * Convierte las respuestas JSON del portal en el modelo de dominio. Una
 * entrada sin id o sin coordenadas se descarta sin invalidar la página.
 */
object ZaragozaParser {

    fun parseBiziStations(body: String): Outcome<Page<BiziStation>> =
        parsePage(body, BiziStationDto.serializer()) { dto ->
            val id = dto.id ?: return@parsePage null
            val position = dto.geometry?.let { Coordinates.fromGeoJson(it.coordinates) } ?: return@parsePage null
            val (number, name) = splitBiziTitle(dto.title ?: dto.address ?: id)
            BiziStation(
                key = StopKey(TransportMode.BIZI, id),
                number = number,
                name = name,
                position = position,
                bikesAvailable = dto.bicisDisponibles ?: 0,
                docksAvailable = dto.anclajesDisponibles ?: 0,
                inService = dto.estado.equals("IN_SERVICE", ignoreCase = true),
                lastUpdated = dto.lastUpdated,
            )
        }

    fun parseBusStops(body: String): Outcome<Page<BusStop>> =
        parsePage(body, BusStopDto.serializer()) { dto ->
            val id = dto.id ?: return@parsePage null
            val position = dto.geometry?.let { Coordinates.fromGeoJson(it.coordinates) } ?: return@parsePage null
            val title = BusStopTitle.parse(dto.title.orEmpty())
            val number = title.number ?: id.substringAfterLast('-')
            BusStop(
                key = StopKey(TransportMode.BUS, id),
                number = number,
                name = title.name.ifEmpty { "Poste $number" },
                position = position,
                lines = title.lines,
            )
        }

    fun parseTramStops(body: String): Outcome<Page<TramStop>> =
        parsePage(body, TramStopDto.serializer()) { dto ->
            val id = dto.id ?: return@parsePage null
            val position = dto.geometry?.let { Coordinates.fromGeoJson(it.coordinates) } ?: return@parsePage null
            TramStop(
                key = StopKey(TransportMode.TRAM, id),
                name = prettifyUpperCase(dto.title ?: id),
                position = position,
                lines = dto.destinos.mapNotNull { it.linea?.trim()?.ifEmpty { null } }.distinct().ifEmpty { listOf("L1") },
            )
        }

    /** Detalle de un poste de autobús con sus tiempos (`poste-autobus/tuzsa-688.json`). */
    fun parseBusArrivals(apiId: String, body: String): Outcome<StopArrivals> =
        parseObject(body, BusStopDto.serializer()) { dto ->
            val arrivals = dto.destinos.flatMap { destination ->
                val line = destination.linea?.trim().orEmpty()
                val to = cleanDestination(destination.destino)
                listOfNotNull(destination.primero, destination.segundo)
                    .mapNotNull { estimateOf(it) }
                    .map { Arrival(line = line, destination = to, estimate = it) }
            }
            StopArrivals(StopKey(TransportMode.BUS, apiId), arrivals, emptyList(), ArrivalSource.CITY_API)
        }

    /** Detalle de una parada de tranvía: sus próximos tranvías y avisos. */
    fun parseTramArrivals(apiId: String, body: String): Outcome<StopArrivals> =
        parseObject(body, TramStopDto.serializer()) { dto -> tramArrivals(apiId, dto) }

    /**
     * Todas las paradas del tranvía con sus tiempos, del listado
     * (`parada-tranvia.json`): una petición de ~4 KB en vez de una por parada.
     */
    fun parseTramBoard(body: String): Outcome<List<StopArrivals>> =
        when (val page = parsePage(body, TramStopDto.serializer()) { dto -> dto.id?.let { tramArrivals(it, dto) } }) {
            is Outcome.Success -> Outcome.Success(page.value.items)
            is Outcome.Failure -> page
        }

    private fun tramArrivals(apiId: String, dto: TramStopDto): StopArrivals {
        val arrivals = dto.destinos.map { destination ->
            val minutes = destination.minutos
            Arrival(
                line = destination.linea?.trim().orEmpty().ifEmpty { "L1" },
                destination = prettifyUpperCase(destination.destino.orEmpty()),
                estimate = when {
                    minutes == null -> ArrivalEstimate.NoEstimate("")
                    minutes <= 0 -> ArrivalEstimate.AtStop
                    else -> ArrivalEstimate.InMinutes(minutes)
                },
            )
        }
        // Los avisos fijos del servicio empiezan por "."; van al final y sin el punto.
        val messages = dto.mensajes.map { it.trim() }.filter { it.isNotEmpty() }
            .sortedBy { it.startsWith(".") }
            .map { it.trimStart('.').trim() }
        return StopArrivals(
            StopKey(TransportMode.TRAM, apiId), arrivals, messages, ArrivalSource.CITY_API,
            updatedAt = dto.lastUpdated?.let { runCatching { LocalDateTime.parse(it.trim()) }.getOrNull() },
        )
    }

    private fun <D, T : Any> parsePage(body: String, itemSerializer: KSerializer<D>, convert: (D) -> T?): Outcome<Page<T>> =
        parseObject(body, PageDto.serializer(itemSerializer)) { page ->
            val items = page.result.mapNotNull(convert)
            Page(items = items, start = page.start ?: 0, totalCount = page.totalCount ?: items.size, rows = page.result.size)
        }

    private fun <D, T> parseObject(body: String, serializer: KSerializer<D>, convert: (D) -> T): Outcome<T> = try {
        val root = lenientJson.parseToJsonElement(body)
        upstreamError(root)?.let { return Outcome.Failure(it) }
        Outcome.Success(convert(lenientJson.decodeFromJsonElement(serializer, root)))
    } catch (e: IllegalArgumentException) { // SerializationException es una IllegalArgumentException
        Outcome.Failure(DataError.MalformedResponse(e.message ?: "JSON ilegible"))
    }

    /** El portal responde 200 con `{"status":400,"mensaje":"..."}` cuando no consigue hablar con Avanza. */
    private fun upstreamError(root: JsonElement): DataError? {
        val obj = root as? JsonObject ?: return null
        val status = (obj["status"] as? JsonPrimitive)?.intOrNull ?: return null
        if (status in 200..299) return null
        val message = (obj["mensaje"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return DataError.UpstreamUnavailable("status=$status $message".trim())
    }

    private fun estimateOf(element: JsonElement): ArrivalEstimate? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.intOrNull?.let { return ArrivalEstimate.InMinutes(it) }
        val text = primitive.contentOrNull ?: return null
        return if (text.isBlank()) null else ArrivalText.parse(text)
    }

    private val BIZI_NUMBER = Regex("""^\s*(\d+)\s*-\s*(.*)$""")

    /** `"193- Pza. La Ermita"` → `("193", "Pza. La Ermita")`. */
    fun splitBiziTitle(title: String): Pair<String?, String> {
        val match = BIZI_NUMBER.find(title) ?: return null to title.trim()
        return match.groupValues[1] to match.groupValues[2].trim()
    }

    /** Avanza termina los destinos con coma: "FUENTE JUNQUERA,". */
    internal fun cleanDestination(raw: String?): String =
        prettifyUpperCase(raw.orEmpty().trim().trimEnd(',', '.').trim())

    private val MINOR_WORDS = setOf("de", "del", "la", "las", "los", "el", "y", "a", "en")
    private val LINE_CODE = Regex("""[a-z]?\d+[a-z]?""")

    /** "AVENIDA DE LA ACADEMIA" → "Avenida de la Academia". Deja intacto lo que ya trae minúsculas. */
    fun prettifyUpperCase(text: String): String {
        if (text.any { it.isLowerCase() }) return text.trim()
        return text.trim().lowercase().split(' ').filter { it.isNotEmpty() }.mapIndexed { index, word ->
            when {
                word.matches(LINE_CODE) -> word.uppercase() // L1, N4, 23
                index > 0 && word in MINOR_WORDS -> word
                else -> word.replaceFirstChar { it.titlecase() }
            }
        }.joinToString(" ")
    }
}
