package es.zazamoving.core.geocode

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import kotlinx.serialization.Serializable

/** Un resultado de búsqueda de direcciones: lo que se pinta en la lista. */
data class PlaceResult(
    val name: String,
    /** Segunda línea: calle y barrio, p. ej. "Plaza de Roma · Delicias". */
    val detail: String,
    val position: Coordinates,
    /** Su elemento en OpenStreetMap ("node/259497568"), para enlazar a su ficha. */
    val osmRef: String? = null,
)

/** Buscador de direcciones Photon (datos de OpenStreetMap), acotado a Zaragoza. */
object Photon {
    private const val BASE = "https://photon.komoot.io/api/"

    /** Para abrir la conexión antes de la primera búsqueda. */
    const val WARM_UP_URL = "https://photon.komoot.io/"

    /**
     * Caja que cubre Zaragoza y su área (Utebo, Cuarte, Villanueva…): fuera
     * de ella no hay ni Bizi ni bus urbano. Sesgo hacia la plaza del Pilar.
     */
    private const val BBOX = "-1.05,41.55,-0.75,41.78"

    fun searchUrl(query: String, near: Coordinates, limit: Int = 8): String =
        BASE + "?q=" + java.net.URLEncoder.encode(query, "UTF-8") +
            "&bbox=$BBOX&lat=${near.latitude}&lon=${near.longitude}&limit=$limit"

    /** Qué hay en un punto (la calle o el sitio más cercano), para nombrar un punto pulsado en el mapa. */
    fun reverseUrl(position: Coordinates): String =
        "https://photon.komoot.io/reverse?lat=${position.latitude}&lon=${position.longitude}&limit=1"

    fun parse(body: String): Outcome<List<PlaceResult>> {
        val collection = try {
            lenientJson.decodeFromString(PhotonCollectionDto.serializer(), body)
        } catch (e: Exception) {
            return Outcome.Failure(DataError.MalformedResponse(e.message ?: "photon"))
        }
        val results = collection.features.mapNotNull { it.toResult() }
        // Photon devuelve a veces el mismo sitio dos veces (andén y parada, nodo y vía).
        return Outcome.Success(results.distinctBy { it.name to it.detail })
    }

    private fun PhotonFeatureDto.toResult(): PlaceResult? {
        val coordinates = geometry?.coordinates ?: return null
        val position = Coordinates.fromGeoJson(coordinates) ?: return null
        val p = properties
        val street = listOfNotNull(p.street, p.housenumber).joinToString(" ").ifBlank { null }
        val name = p.name ?: street ?: return null
        val area = p.district ?: p.locality ?: p.city
        val detail = listOfNotNull(
            street.takeIf { it != name },
            area,
            p.city.takeIf { it != null && it != area && it != "Zaragoza" },
        ).joinToString(" · ")
        val osmRef = Pois.osmRefOf(p.osm_type, p.osm_id)
        return PlaceResult(name, detail, position, osmRef)
    }
}

@Serializable
internal data class PhotonCollectionDto(val features: List<PhotonFeatureDto> = emptyList())

@Serializable
internal data class PhotonFeatureDto(
    val geometry: PhotonGeometryDto? = null,
    val properties: PhotonPropertiesDto = PhotonPropertiesDto(),
)

@Serializable
internal data class PhotonGeometryDto(val coordinates: List<Double> = emptyList())

@Serializable
internal data class PhotonPropertiesDto(
    val name: String? = null,
    val street: String? = null,
    val housenumber: String? = null,
    val district: String? = null,
    val locality: String? = null,
    val city: String? = null,
    @Suppress("PropertyName") val osm_type: String? = null,
    @Suppress("PropertyName") val osm_id: Long? = null,
    @Suppress("PropertyName") val osm_key: String? = null,
    @Suppress("PropertyName") val osm_value: String? = null,
)
