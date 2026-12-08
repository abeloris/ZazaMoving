package es.zazamoving.core.zaragoza

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/**
 * Feed GBFS oficial de Bizi (el del operador, PBSC), el mismo que usa
 * Transitous. Sus `station_id` son los ids del portal del Ayuntamiento ("279"
 * es la 193- Pza. La Ermita en los dos), así que favoritos y caché valen igual.
 *
 * Es la fuente principal desde que el portal empezó a contestar 200 sin cuerpo
 * (comprobado el 05/12/2026); el portal queda de respaldo.
 */
object BiziGbfs {
    private const val BASE = "https://zaragoza.publicbikesystem.net/customer/gbfs/v2/es"
    const val STATION_INFORMATION = "$BASE/station_information"
    const val STATION_STATUS = "$BASE/station_status"

    private val ZARAGOZA = ZoneId.of("Europe/Madrid")

    /** Une la información fija (nombre, sitio) con el estado de cada estación. */
    fun parse(informationBody: String, statusBody: String): Outcome<List<BiziStation>> {
        val information = decode(informationBody, InformationDto.serializer()) ?: return malformed("station_information")
        val status = decode(statusBody, StatusDto.serializer()) ?: return malformed("station_status")
        val byId = status.data.stations.associateBy { it.station_id }
        val stations = information.data.stations.mapNotNull { info ->
            val id = info.station_id.ifEmpty { return@mapNotNull null }
            val live = byId[id] ?: return@mapNotNull null
            if (info.lat == 0.0 || info.lon == 0.0) return@mapNotNull null
            val (number, name) = ZaragozaParser.splitBiziTitle(info.name)
            BiziStation(
                key = StopKey(TransportMode.BIZI, id),
                number = number,
                name = name,
                position = Coordinates(info.lat, info.lon),
                bikesAvailable = live.num_bikes_available,
                docksAvailable = live.num_docks_available,
                inService = live.is_installed && live.is_renting && live.is_returning &&
                    live.status.equals("IN_SERVICE", ignoreCase = true),
                lastUpdated = live.last_reported.takeIf { it > 0 }?.let {
                    LocalDateTime.ofInstant(Instant.ofEpochSecond(it), ZARAGOZA).toString()
                },
            )
        }
        return if (stations.isEmpty()) malformed("sin estaciones") else Outcome.Success(stations)
    }

    private fun <T> decode(body: String, serializer: kotlinx.serialization.KSerializer<T>): T? = try {
        if (body.isBlank()) null else lenientJson.decodeFromString(serializer, body)
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun malformed(detail: String) = Outcome.Failure(DataError.MalformedResponse("GBFS Bizi: $detail"))

    @Serializable
    internal data class InformationDto(val data: InformationData = InformationData())

    @Serializable
    internal data class InformationData(val stations: List<InfoStation> = emptyList())

    @Suppress("PropertyName")
    @Serializable
    internal data class InfoStation(
        val station_id: String = "",
        val name: String = "",
        val lat: Double = 0.0,
        val lon: Double = 0.0,
    )

    @Serializable
    internal data class StatusDto(val data: StatusData = StatusData())

    @Serializable
    internal data class StatusData(val stations: List<StatusStation> = emptyList())

    @Suppress("PropertyName")
    @Serializable
    internal data class StatusStation(
        val station_id: String = "",
        val num_bikes_available: Int = 0,
        val num_docks_available: Int = 0,
        val status: String = "IN_SERVICE",
        val is_installed: Boolean = true,
        val is_renting: Boolean = true,
        val is_returning: Boolean = true,
        val last_reported: Long = 0,
    )
}
