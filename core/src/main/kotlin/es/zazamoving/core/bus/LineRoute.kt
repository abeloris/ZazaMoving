package es.zazamoving.core.bus

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.lenientJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * El recorrido de una línea de bus para dibujarlo: sus trazados (ida, vuelta
 * y variantes), sus postes y hacia dónde va.
 */
data class LineRoute(
    val line: String,
    /** Cada trazado, sin repetir (las variantes cortas que comparten trazado salen una vez). */
    val shapes: List<List<Coordinates>>,
    /** Números de poste, en orden de recorrido y sin repetir. */
    val stops: List<String>,
    /** Destinos, de los recorridos más largos a los más cortos ("Parque Goya", "Seminario"). */
    val headsigns: List<String>,
    /** Color oficial `RRGGBB`, o vacío. */
    val color: String,
    /** Línea de barrio rural: sus postes son `rural-N`, no `tuzsa-N`. */
    val rural: Boolean,
) {
    companion object {
        /** De la red incluida en la app (GTFS de Avanza), o `null` si la línea no está. */
        fun fromNetwork(network: BusNetwork, line: String): LineRoute? {
            val patterns = network.patterns.filter { it.line.equals(line, ignoreCase = true) }
                .sortedByDescending { it.stops.size }
            if (patterns.isEmpty()) return null
            return LineRoute(
                line = patterns.first().line,
                shapes = patterns.distinctBy { it.shapeKey }.map { it.shape }.filter { it.size >= 2 },
                stops = patterns.flatMap { it.stops }.distinct(),
                headsigns = patterns.map { it.headsign.trim() }.filter { it.isNotEmpty() }.distinct(),
                color = patterns.first().color,
                rural = isRural(line),
            )
        }

        /** Las líneas de barrio rural son las de tres cifras: 101, 201, 501, 601–605. */
        fun isRural(line: String): Boolean = line.toIntOrNull()?.let { it >= 100 } ?: false

        /**
         * Nombres con los que el portal puede tener la línea: tal cual, en
         * mayúsculas ("CI1") y, las rurales, con su primera ruta ("501R1").
         */
        fun apiIds(line: String): List<String> =
            listOfNotNull(line, line.uppercase(), if (isRural(line)) "${line}R1" else null).distinct()
    }
}

/**
 * Recorrido de una línea del portal municipal
 * (`transporte-urbano/linea-autobus/{id}.json`): uno o dos MultiLineString
 * con los trazados y un punto por poste ("Poste 775"), en orden.
 */
object LineRouteParser {

    @Serializable
    private data class Page(val result: List<Item> = emptyList())

    @Serializable
    private data class Item(val description: String? = null, val geometry: Geometry? = null)

    @Serializable
    private data class Geometry(val type: String? = null, val coordinates: JsonElement? = null)

    private val POSTE = Regex("""(?i)poste\s+(\d+)""")

    /** El recorrido, o `null` si el portal no tiene trazado para esa línea (responde vacío). */
    fun parse(body: String, line: String): Outcome<LineRoute?> {
        if (body.isBlank()) return Outcome.Success(null)
        return try {
            val page = lenientJson.decodeFromString(Page.serializer(), body)
            val shapes = page.result.filter { it.geometry?.type.equals("MultiLineString", true) || it.geometry?.type.equals("LineString", true) }
                .flatMap { lines(it.geometry?.coordinates) }
                .filter { it.size >= 2 }
            val stops = page.result.mapNotNull { item -> item.description?.let { POSTE.find(it)?.groupValues?.get(1) } }.distinct()
            if (shapes.isEmpty()) {
                Outcome.Success(null)
            } else {
                Outcome.Success(LineRoute(line, shapes, stops, emptyList(), "", LineRoute.isRural(line)))
            }
        } catch (e: IllegalArgumentException) {
            Outcome.Failure(DataError.MalformedResponse(e.message ?: "recorrido ilegible"))
        }
    }

    /** LineString → una lista; MultiLineString → una por parte. */
    private fun lines(element: JsonElement?): List<List<Coordinates>> {
        val array = element as? JsonArray ?: return emptyList()
        val first = array.firstOrNull() as? JsonArray ?: return emptyList()
        return if (first.firstOrNull() is JsonPrimitive) listOf(points(array)) else array.map { points(it as? JsonArray) }
    }

    private fun points(array: JsonArray?): List<Coordinates> = array.orEmpty().mapNotNull { point ->
        val values = (point as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull } ?: return@mapNotNull null
        Coordinates.fromGeoJson(values)
    }
}
