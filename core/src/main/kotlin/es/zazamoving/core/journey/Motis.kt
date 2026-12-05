package es.zazamoving.core.journey

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.Polyline
import es.zazamoving.core.lenientJson
import es.zazamoving.core.zaragoza.ZaragozaParser
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * Planificador MOTIS 2 de Transitous (transitous.org): GTFS de tranvía y
 * autobuses más el GBFS de Bizi, con rutas a pie y en bici por OpenStreetMap.
 *
 * Se hacen varias consultas y se unen: una con transporte público (y andar),
 * otra sólo con tranvía y otra que permite coger una Bizi como viaje completo
 * o para llegar a / salir de la parada. Así siempre aparecen las familias de
 * opciones, en lugar de que el algoritmo esconda unas tras otras.
 *
 * Autobuses: Transitous carga también los autocares de ALSA y los regionales
 * del Gobierno de Aragón, que paran en Zaragoza pero no sirven para moverse por
 * la ciudad (salen pocas veces al día y van a otros pueblos). Sólo se aceptan
 * los tramos de bus del GTFS del transporte urbano (Avanza Zaragoza); los
 * viajes con cualquier otro bus se descartan. Si ese GTFS no tiene servicio
 * (p. ej. ha caducado), la consulta de tranvía asegura que haya alternativas.
 */
object Motis {
    private const val BASE = "https://api.transitous.org/api/v6/plan"

    /** Para abrir la conexión antes de la primera búsqueda. */
    const val WARM_UP_URL = "https://api.transitous.org/"

    enum class Query { TRANSIT, TRAM, BIZI }

    /** Prefijo de los ids de parada del GTFS urbano de Avanza Zaragoza en Transitous. */
    internal const val URBAN_BUS_FEED = "es-Transporte-urbano-de-Zaragoza_"

    fun planUrl(
        from: Coordinates,
        to: Coordinates,
        departureMillis: Long?,
        query: Query,
        options: PlanOptions = PlanOptions(),
    ): String {
        val params = buildList {
            add("fromPlace=${from.latitude},${from.longitude}")
            add("toPlace=${to.latitude},${to.longitude}")
            departureMillis?.let { add("time=${Instant.ofEpochMilli(it)}") }
            add("numItineraries=5")
            add("language=es")
            options.pace.metersPerSecond?.let { add("pedestrianSpeed=$it") }
            if (options.accessible) add("pedestrianProfile=WHEELCHAIR")
            when (query) {
                Query.TRANSIT -> {
                    add("directModes=WALK")
                    add("preTransitModes=WALK")
                    add("postTransitModes=WALK")
                }
                Query.TRAM -> {
                    add("directModes=WALK")
                    add("preTransitModes=WALK")
                    add("postTransitModes=WALK")
                    add("transitModes=TRAM")
                }
                Query.BIZI -> {
                    add("directModes=RENTAL")
                    add("preTransitModes=WALK,RENTAL")
                    add("postTransitModes=WALK,RENTAL")
                    // Hasta 20 min de bici para llegar a la parada: Zaragoza es llana.
                    add("maxPreTransitTime=1200")
                    add("maxPostTransitTime=1200")
                    add("maxDirectTime=3600")
                }
            }
        }
        return BASE + "?" + params.joinToString("&")
    }

    fun parsePlan(body: String): Outcome<List<Journey>> {
        val plan = try {
            lenientJson.decodeFromString(PlanDto.serializer(), body)
        } catch (e: Exception) {
            return Outcome.Failure(DataError.MalformedResponse(e.message ?: "motis"))
        }
        val journeys = (plan.direct + plan.itineraries)
            .filter { itinerary -> itinerary.legs.all { it.isAllowedBus() } }
            .mapNotNull { it.toJourney() }
        return Outcome.Success(journeys)
    }

    /** Un tramo que no es de bus siempre vale; uno de bus, sólo si es urbano. */
    private fun LegDto.isAllowedBus(): Boolean {
        if (mode != "BUS" && mode != "COACH") return true
        return from.stopId.startsWith(URBAN_BUS_FEED) ||
            agencyName.orEmpty().startsWith("Avanza Zaragoza", ignoreCase = true)
    }

    private fun ItineraryDto.toJourney(): Journey? {
        val parsed = legs.mapNotNull { it.toLeg() }
        if (parsed.isEmpty() || parsed.size != legs.size) return null
        // Tramos a pie de 0 m (p. ej. dejar la bici y entrar en la parada) no dicen nada.
        val meaningful = parsed.filterNot { it.mode == LegMode.WALK && it.durationMillis < 30_000 && (it.distanceMeters ?: 0.0) < 30 }
        return Journey(meaningful.ifEmpty { parsed })
    }

    private fun LegDto.toLeg(): Leg? {
        val start = parseInstant(startTime) ?: return null
        val end = parseInstant(endTime) ?: return null
        val legMode = when (mode) {
            "WALK" -> LegMode.WALK
            "RENTAL", "BIKE" -> LegMode.BIZI
            "BUS", "COACH" -> LegMode.BUS
            "TRAM" -> LegMode.TRAM
            else -> LegMode.OTHER
        }
        return Leg(
            mode = legMode,
            from = from.toPlace(),
            to = to.toPlace(),
            startMillis = start,
            endMillis = end,
            distanceMeters = distance,
            line = lineName(legMode, routeShortName),
            headsign = headsign,
            intermediateStops = intermediateStops.size,
            stops = intermediateStops.map { it.toPlace() },
            realTime = realTime,
            shape = legGeometry?.let { Polyline.decode(it.points, it.precision) }.orEmpty(),
        )
    }

    /** El GTFS del tranvía llama "TRA" a la única línea; en la calle es la L1. */
    private fun lineName(mode: LegMode, shortName: String?): String? = when (mode) {
        LegMode.WALK, LegMode.BIZI -> null
        LegMode.TRAM -> if (shortName.isNullOrBlank() || shortName == "TRA") "L1" else shortName
        else -> shortName?.ifBlank { null }
    }

    private fun PlaceDto.toPlace(): LegPlace {
        val label = name.takeUnless { it == "START" || it == "END" }.orEmpty()
        // Las estaciones Bizi del GBFS se llaman como en el portal: "105-Dr. Horno: Sacramento".
        val (biziNumber, cleanName) = ZaragozaParser.splitBiziTitle(label)
        return LegPlace(name = cleanName.ifEmpty { label }, position = Coordinates(lat, lon), biziNumber = biziNumber)
    }

    private fun parseInstant(text: String?): Long? = try {
        text?.let { Instant.parse(it).toEpochMilli() }
    } catch (e: Exception) {
        null
    }
}

@Serializable
internal data class PlanDto(
    val direct: List<ItineraryDto> = emptyList(),
    val itineraries: List<ItineraryDto> = emptyList(),
)

@Serializable
internal data class ItineraryDto(val legs: List<LegDto> = emptyList())

@Serializable
internal data class LegDto(
    val mode: String = "",
    val from: PlaceDto = PlaceDto(),
    val to: PlaceDto = PlaceDto(),
    val startTime: String? = null,
    val endTime: String? = null,
    val distance: Double? = null,
    val routeShortName: String? = null,
    val agencyName: String? = null,
    val headsign: String? = null,
    val realTime: Boolean = false,
    val intermediateStops: List<PlaceDto> = emptyList(),
    val legGeometry: PolylineDto? = null,
)

@Serializable
internal data class PlaceDto(
    val name: String = "",
    val stopId: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
)

@Serializable
internal data class PolylineDto(val points: String = "", val precision: Int = 6)
