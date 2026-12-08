package es.zazamoving.core.zaragoza

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.lenientJson
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.ArrivalSource
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import java.net.URLEncoder
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * Horario del tranvía en Transitous (GTFS, sin tiempo real), respaldo del Ayuntamiento.
 * Mismos andenes y sentidos, con cuatro cifras: 101 → `es-Tranvía-de-Zaragoza_0101`.
 */
object TramSchedule {

    /** Un paso previsto: a qué hora y hacia dónde. */
    data class Departure(val at: Instant, val line: String, val destination: String)

    private const val BASE = "https://api.transitous.org/api/v5/stoptimes"
    private const val STOP_PREFIX = "es-Tranvía-de-Zaragoza_"

    /** Más allá, un paso previsto ya no ayuda en una lista de "próximos". */
    const val HORIZON_MINUTES = 90

    fun stopId(apiId: String): String = STOP_PREFIX + apiId.padStart(4, '0')

    fun url(apiId: String, count: Int): String =
        "$BASE?stopId=${URLEncoder.encode(stopId(apiId), "UTF-8")}&n=$count"

    /**
     * Los pasos de la respuesta, por andén (número del Ayuntamiento, sin ceros
     * delante). Transitous a veces trae también el andén de enfrente (pedir
     * 1301 da 1301 y 1302): se aprovechan los dos.
     */
    fun parse(body: String): Outcome<Map<String, List<Departure>>> {
        val dto = try {
            lenientJson.decodeFromString(StopTimesDto.serializer(), body)
        } catch (e: Exception) {
            return Outcome.Failure(DataError.MalformedResponse(e.message ?: "stoptimes"))
        }
        val departures = dto.stopTimes.mapNotNull { time ->
            if (time.cancelled || time.tripCancelled) return@mapNotNull null
            val apiId = time.place.stopId?.takeIf { it.startsWith(STOP_PREFIX) }
                ?.removePrefix(STOP_PREFIX)?.trimStart('0')?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val at = (time.place.departure ?: time.place.arrival)?.let { runCatching { Instant.parse(it) }.getOrNull() }
                ?: return@mapNotNull null
            apiId to Departure(at, lineName(time.routeLongName), ZaragozaParser.prettifyUpperCase(time.headsign.orEmpty()))
        }
        return Outcome.Success(departures.groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.sortedBy { it.at } })
    }

    /** "Tranvía L1 Valdespartera - …" → "L1" (como lo llama el Ayuntamiento). */
    private fun lineName(longName: String?): String =
        longName?.let { Regex("""\bL\d+\b""").find(it)?.value } ?: "L1"

    /**
     * Los pasos de [departures] desde [now] como llegadas de la parada, en
     * minutos, marcadas como horario ([ArrivalSource.TRANSITOUS_SCHEDULE]).
     * Las que ya han pasado o quedan muy lejos no salen.
     */
    fun arrivals(apiId: String, departures: List<Departure>, now: Instant, limit: Int = 4): StopArrivals {
        val upcoming = departures.mapNotNull { departure ->
            val seconds = departure.at.epochSecond - now.epochSecond
            if (seconds < 0) return@mapNotNull null
            val minutes = ((seconds + 59) / 60).toInt()
            if (minutes > HORIZON_MINUTES) return@mapNotNull null
            Arrival(
                line = departure.line,
                destination = departure.destination,
                estimate = if (minutes <= 0) ArrivalEstimate.AtStop else ArrivalEstimate.InMinutes(minutes),
            )
        }.take(limit)
        return StopArrivals(StopKey(TransportMode.TRAM, apiId), upcoming, emptyList(), ArrivalSource.TRANSITOUS_SCHEDULE)
    }

    @Serializable
    private data class StopTimesDto(val stopTimes: List<StopTimeDto> = emptyList())

    @Serializable
    private data class StopTimeDto(
        val place: PlaceDto,
        val headsign: String? = null,
        val routeLongName: String? = null,
        val cancelled: Boolean = false,
        val tripCancelled: Boolean = false,
    )

    @Serializable
    private data class PlaceDto(val stopId: String? = null, val arrival: String? = null, val departure: String? = null)
}
