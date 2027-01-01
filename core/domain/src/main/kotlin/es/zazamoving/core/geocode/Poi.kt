package es.zazamoving.core.geocode

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Un comercio o sitio de OpenStreetMap cerca de donde se mira el mapa (de
 * Photon). Sólo lo justo para pintarlo y nombrarlo; el resto, al tocarlo.
 */
data class Poi(
    val osmRef: String,
    val name: String,
    val position: Coordinates,
    /** Clave y valor de OSM: "amenity" / "restaurant". */
    val key: String,
    val value: String,
    /** "Plaza de España 6", si se sabe. */
    val address: String,
)

/** Lo que se lee al tocar un sitio (Nominatim, con sus etiquetas de OSM). */
data class PoiDetails(
    val openingHours: String? = null,
    val phone: String? = null,
    val website: String? = null,
    val cuisine: String? = null,
    val wheelchair: Boolean? = null,
)

object Pois {
    /** Qué tipos de sitio se piden: comercios y servicios, no farolas ni papeleras. */
    private val KEYS = listOf("shop", "amenity", "tourism", "leisure", "craft", "office")

    /** Hasta [limit] sitios a menos de [radiusKm] de [centre] (Photon "reverse" con filtro). */
    fun nearbyUrl(centre: Coordinates, radiusKm: Double, limit: Int = 60): String =
        "https://photon.komoot.io/reverse?lat=${centre.latitude}&lon=${centre.longitude}&limit=$limit&radius=$radiusKm" +
            KEYS.joinToString("") { "&osm_tag=$it" }

    /** Las etiquetas de un sitio en Nominatim (una petición, sólo al tocarlo). */
    fun detailsUrl(osmRef: String): String? {
        val (type, id) = osmRef.split('/').takeIf { it.size == 2 } ?: return null
        val letter = when (type) {
            "node" -> "N"
            "way" -> "W"
            "relation" -> "R"
            else -> return null
        }
        return "https://nominatim.openstreetmap.org/lookup?osm_ids=$letter$id&format=jsonv2&extratags=1&addressdetails=0"
    }

    fun parseNearby(body: String): Outcome<List<Poi>> = try {
        val collection = lenientJson.decodeFromString(PhotonCollectionDto.serializer(), body)
        Outcome.Success(
            collection.features.mapNotNull { feature ->
                val p = feature.properties
                val position = feature.geometry?.coordinates?.let { Coordinates.fromGeoJson(it) } ?: return@mapNotNull null
                val name = p.name?.trim()?.ifEmpty { null } ?: return@mapNotNull null
                val ref = osmRefOf(p.osm_type, p.osm_id) ?: return@mapNotNull null
                val address = listOfNotNull(p.street, p.housenumber).joinToString(" ")
                Poi(ref, name, position, p.osm_key.orEmpty(), p.osm_value.orEmpty(), address)
            }.distinctBy { it.osmRef },
        )
    } catch (e: IllegalArgumentException) {
        Outcome.Failure(DataError.MalformedResponse(e.message ?: "photon"))
    }

    fun parseDetails(body: String): Outcome<PoiDetails> = try {
        val first = lenientJson.decodeFromString(LookupDto.serializer(), "{\"items\":$body}").items.firstOrNull()
        val tags = first?.extratags.orEmpty()
        fun tag(vararg keys: String) = keys.firstNotNullOfOrNull { (tags[it] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null } }
        Outcome.Success(
            PoiDetails(
                openingHours = tag("opening_hours"),
                phone = tag("phone", "contact:phone"),
                website = tag("website", "contact:website", "url"),
                cuisine = tag("cuisine"),
                wheelchair = tag("wheelchair")?.let { it == "yes" || it == "designated" },
            ),
        )
    } catch (e: IllegalArgumentException) {
        Outcome.Failure(DataError.MalformedResponse(e.message ?: "nominatim"))
    }

    internal fun osmRefOf(type: String?, id: Long?): String? = id?.let {
        when (type) {
            "N" -> "node/$it"
            "W" -> "way/$it"
            "R" -> "relation/$it"
            else -> null
        }
    }

    /**
     * El horario de OSM un poco más legible: "Mo-Fr 09:00-14:00; Sa off" →
     * "L-V 09:00-14:00 · S cerrado". No interpreta reglas raras: las deja tal cual.
     */
    fun readableHours(raw: String): String {
        val days = mapOf("Mo" to "L", "Tu" to "M", "We" to "X", "Th" to "J", "Fr" to "V", "Sa" to "S", "Su" to "D", "PH" to "festivos")
        var text = raw.replace(";", " ·").replace(Regex("""\boff\b"""), "cerrado").replace("24/7", "24 h, todos los días")
        days.forEach { (en, es) -> text = text.replace(Regex("""\b$en\b"""), es) }
        return text.replace(Regex("""\s+"""), " ").trim()
    }

    /**
     * Búsqueda en Nominatim acotada a Zaragoza: encuentra cosas que Photon
     * ordena mal (portales, equipamientos). Sus normas no permiten buscar
     * mientras se escribe: sólo al pulsar "Buscar".
     */
    fun searchUrl(query: String): String =
        "https://nominatim.openstreetmap.org/search?q=" + java.net.URLEncoder.encode(query, "UTF-8") +
            "&format=jsonv2&limit=10&viewbox=-1.05,41.78,-0.75,41.55&bounded=1"

    fun parseSearch(body: String): Outcome<List<PlaceResult>> = try {
        val items = lenientJson.decodeFromString(SearchDto.serializer(), "{\"items\":$body}").items
        Outcome.Success(
            items.mapNotNull { item ->
                val lat = item.lat.toDoubleOrNull() ?: return@mapNotNull null
                val lon = item.lon.toDoubleOrNull() ?: return@mapNotNull null
                // "Centro Cívico Delicias, Calle Alfamén, La Almozara, Zaragoza, …": nombre y lo siguiente como detalle.
                val parts = item.display_name.split(", ")
                val name = item.name?.ifBlank { null } ?: parts.firstOrNull() ?: return@mapNotNull null
                val detail = parts.drop(1).take(2).filter { it != "Zaragoza" }.joinToString(" · ")
                val ref = item.osm_id?.let { id -> item.osm_type?.let { "$it/$id" } }
                PlaceResult(name, detail, Coordinates(lat, lon), ref)
            },
        )
    } catch (e: IllegalArgumentException) {
        Outcome.Failure(DataError.MalformedResponse(e.message ?: "nominatim"))
    }

    @Suppress("PropertyName")
    @Serializable
    private data class SearchItemDto(
        val lat: String = "",
        val lon: String = "",
        val name: String? = null,
        val display_name: String = "",
        val osm_type: String? = null,
        val osm_id: Long? = null,
    )

    @Serializable
    private data class SearchDto(val items: List<SearchItemDto> = emptyList())

    @Serializable
    private data class LookupDto(val items: List<LookupItemDto> = emptyList())

    @Serializable
    private data class LookupItemDto(val extratags: JsonObject? = null)
}

/**
 * Nombre en español del tipo de sitio ("restaurant" → "Restaurante"). Los
 * más comunes; el resto, por la familia ("Tienda", "Servicio").
 */
object PoiCategory {
    private val NAMES = mapOf(
        "restaurant" to "Restaurante", "cafe" to "Cafetería", "bar" to "Bar", "pub" to "Pub", "fast_food" to "Comida rápida",
        "ice_cream" to "Heladería", "pharmacy" to "Farmacia", "bank" to "Banco", "atm" to "Cajero", "post_office" to "Correos",
        "library" to "Biblioteca", "cinema" to "Cine", "theatre" to "Teatro", "school" to "Colegio", "university" to "Universidad",
        "hospital" to "Hospital", "clinic" to "Clínica", "dentist" to "Dentista", "doctors" to "Médico", "fuel" to "Gasolinera",
        "marketplace" to "Mercado", "police" to "Policía", "townhall" to "Ayuntamiento", "place_of_worship" to "Templo",
        "supermarket" to "Supermercado", "convenience" to "Tienda de alimentación", "bakery" to "Panadería", "butcher" to "Carnicería",
        "clothes" to "Ropa", "shoes" to "Zapatería", "hairdresser" to "Peluquería", "beauty" to "Estética", "books" to "Librería",
        "optician" to "Óptica", "mobile_phone" to "Telefonía", "telecommunication" to "Telefonía", "electronics" to "Electrónica",
        "hardware" to "Ferretería", "florist" to "Floristería", "jewelry" to "Joyería", "kiosk" to "Quiosco", "lottery" to "Lotería",
        "tobacco" to "Estanco", "pastry" to "Pastelería", "greengrocer" to "Frutería", "chemist" to "Droguería", "furniture" to "Muebles",
        "sports" to "Deportes", "bicycle" to "Tienda de bicis", "car_repair" to "Taller", "laundry" to "Lavandería", "dry_cleaning" to "Tintorería",
        "department_store" to "Grandes almacenes", "mall" to "Centro comercial", "pet" to "Mascotas", "toys" to "Juguetería",
        "museum" to "Museo", "hotel" to "Hotel", "hostel" to "Albergue", "guest_house" to "Pensión", "attraction" to "Atracción",
        "gallery" to "Galería", "information" to "Información turística", "fitness_centre" to "Gimnasio", "sports_centre" to "Polideportivo",
        "swimming_pool" to "Piscina", "park" to "Parque", "playground" to "Parque infantil",
    )
    private val FAMILIES = mapOf(
        "shop" to "Tienda", "amenity" to "Servicio", "tourism" to "Turismo", "leisure" to "Ocio", "craft" to "Taller", "office" to "Oficina",
    )

    fun label(key: String, value: String): String = NAMES[value] ?: FAMILIES[key] ?: "Sitio"
}
