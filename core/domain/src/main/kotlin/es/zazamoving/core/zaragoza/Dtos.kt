package es.zazamoving.core.zaragoza

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Lo que devuelve la API, tal cual. Todos los campos son opcionales: el portal
// cambia sin avisar, y una parada mal formada no debe tumbar el listado entero.

@Serializable
internal data class PageDto<T>(
    val totalCount: Int? = null,
    val start: Int? = null,
    val result: List<T> = emptyList(),
)

@Serializable
internal data class GeometryDto(val coordinates: List<Double> = emptyList())

@Serializable
internal data class BiziStationDto(
    val id: String? = null,
    val title: String? = null,
    val address: String? = null,
    val estado: String? = null,
    val bicisDisponibles: Int? = null,
    val anclajesDisponibles: Int? = null,
    val geometry: GeometryDto? = null,
    val lastUpdated: String? = null,
)

@Serializable
internal data class BusStopDto(
    val id: String? = null,
    val title: String? = null,
    val geometry: GeometryDto? = null,
    // Sólo en el detalle de un poste:
    val destinos: List<BusDestinationDto> = emptyList(),
)

/**
 * Un destino de un poste, con los dos próximos pasos como texto ("5 minutos.",
 * "En la parada."). Son [JsonElement] por si algún día llegan como números.
 */
@Serializable
internal data class BusDestinationDto(
    val linea: String? = null,
    val destino: String? = null,
    val primero: JsonElement? = null,
    val segundo: JsonElement? = null,
)

@Serializable
internal data class TramStopDto(
    val id: String? = null,
    val title: String? = null,
    val geometry: GeometryDto? = null,
    val mensajes: List<String> = emptyList(),
    val destinos: List<TramDestinationDto> = emptyList(),
    val lastUpdated: String? = null,
)

@Serializable
internal data class TramDestinationDto(
    val linea: String? = null,
    val destino: String? = null,
    val minutos: Int? = null,
)
