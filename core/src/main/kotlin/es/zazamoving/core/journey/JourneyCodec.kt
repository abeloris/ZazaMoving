package es.zazamoving.core.journey

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import kotlinx.serialization.Serializable

/** Guarda un viaje como JSON (para que la ruta elegida sobreviva a cerrar la app). */
object JourneyCodec {

    fun encode(journey: Journey, destination: String, navigating: Boolean): String =
        lenientJson.encodeToString(SavedJourneyDto.serializer(), SavedJourneyDto(destination, navigating, journey.legs.map { it.toDto() }))

    /** null si el texto no es un viaje válido. */
    fun decode(text: String): SavedJourney? = try {
        val dto = lenientJson.decodeFromString(SavedJourneyDto.serializer(), text)
        if (dto.legs.isEmpty()) null else SavedJourney(Journey(dto.legs.map { it.toLeg() }), dto.destination, dto.navigating)
    } catch (e: IllegalArgumentException) {
        null
    }

    data class SavedJourney(val journey: Journey, val destination: String, val navigating: Boolean)

    private fun Leg.toDto() = LegDto(
        mode.name, from.toDto(), to.toDto(), startMillis, endMillis, distanceMeters, line, headsign,
        intermediateStops, realTime, shape.flatMap { listOf(it.latitude, it.longitude) }, estimated, stops.map { it.toDto() },
    )

    private fun LegDto.toLeg() = Leg(
        mode = LegMode.entries.firstOrNull { it.name == mode } ?: LegMode.OTHER,
        from = from.toPlace(),
        to = to.toPlace(),
        startMillis = start,
        endMillis = end,
        distanceMeters = distance,
        line = line,
        headsign = headsign,
        intermediateStops = intermediate,
        realTime = realTime,
        shape = shape.chunked(2).filter { it.size == 2 }.map { Coordinates(it[0], it[1]) },
        estimated = estimated,
        stops = stops.map { it.toPlace() },
    )

    private fun LegPlace.toDto() = PlaceDto(name, position.latitude, position.longitude, biziNumber)

    private fun PlaceDto.toPlace() = LegPlace(name, Coordinates(lat, lon), bizi)

    @Serializable
    private data class SavedJourneyDto(
        val destination: String = "",
        val navigating: Boolean = false,
        val legs: List<LegDto> = emptyList(),
    )

    @Serializable
    private data class LegDto(
        val mode: String,
        val from: PlaceDto,
        val to: PlaceDto,
        val start: Long,
        val end: Long,
        val distance: Double? = null,
        val line: String? = null,
        val headsign: String? = null,
        val intermediate: Int = 0,
        val realTime: Boolean = false,
        /** lat, lon, lat, lon… */
        val shape: List<Double> = emptyList(),
        val estimated: Boolean = false,
        val stops: List<PlaceDto> = emptyList(),
    )

    @Serializable
    private data class PlaceDto(val name: String = "", val lat: Double = 0.0, val lon: Double = 0.0, val bizi: String? = null)
}
