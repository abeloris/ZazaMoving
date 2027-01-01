package es.zazamoving.core.share

import es.zazamoving.core.geo.Coordinates
import java.net.URLDecoder

/** Lo que se saca de un enlace o texto compartido con la app. */
sealed interface SharedLocation {
    /** Un punto con coordenadas (y su nombre, si el enlace lo trae). */
    data class Point(val position: Coordinates, val name: String = "") : SharedLocation

    /** Sólo un texto que buscar ("Café Levante, Zaragoza"): se busca con Photon. */
    data class Query(val text: String) : SharedLocation

    /** Un enlace corto (maps.app.goo.gl…) que hay que abrir para ver a dónde lleva. */
    data class NeedsRedirect(val url: String) : SharedLocation
}

/**
 * Entiende las formas habituales de compartir un sitio:
 * - `geo:41.65,-0.88`, `geo:0,0?q=41.65,-0.88(Nombre)`, `geo:0,0?q=dirección`;
 * - Google Maps: `/@lat,lon,17z`, `!3dLAT!4dLON`, `?q=lat,lon`, `?query=`, `?ll=`, `/place/Nombre/…`,
 *   y los enlaces cortos `maps.app.goo.gl` / `goo.gl/maps` (hay que seguir la redirección);
 * - Organic Maps / MAPS.ME (`https://omaps.app/…`, `om://`, `ge0://`, `ge0.me`);
 * - OpenStreetMap (`#map=z/lat/lon`, `?mlat=&mlon=`);
 * - coordenadas sueltas en el texto ("41.6563, -0.8780").
 * Un texto compartido suele traer nombre y enlace juntos: se busca el enlace dentro.
 */
object SharedLocationParser {

    fun parse(input: String): SharedLocation? {
        val text = input.trim()
        if (text.isEmpty()) return null
        // Un geo: entero puede llevar espacios en el nombre ("(Café Levante)"): se lee tal cual.
        if (text.startsWith("geo:", ignoreCase = true)) return parseGeo(text)
        val url = URL_IN_TEXT.find(text)?.value?.trimEnd('.', ',', ')', ']')
        // Lo que no es el enlace suele ser el nombre ("Café Levante\nhttps://maps.app.goo.gl/…").
        val label = url?.let { text.replace(it, "").lines().map { l -> l.trim() }.firstOrNull { l -> l.isNotEmpty() } }.orEmpty()
        if (url != null) {
            val parsed = parseUrl(url)
            if (parsed is SharedLocation.Point && parsed.name.isEmpty() && label.isNotEmpty()) return parsed.copy(name = label)
            if (parsed != null) return parsed
        }
        coordinatesIn(text)?.let { return SharedLocation.Point(it, label) }
        // Sin enlace ni coordenadas: un texto corto se busca tal cual.
        return if (url == null && text.length <= MAX_QUERY_LENGTH) SharedLocation.Query(text.lines().first().trim()) else null
    }

    fun parseUrl(url: String): SharedLocation? {
        if (url.startsWith("geo:", ignoreCase = true)) return parseGeo(url)
        Ge0.PREFIXES.firstOrNull { url.startsWith(it) }?.let { return Ge0.parse(url.removePrefix(it)) }
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        return when {
            host == "maps.app.goo.gl" || (host == "goo.gl" && "/maps" in url) -> SharedLocation.NeedsRedirect(url)
            "google." in host -> parseGoogle(url)
            host.endsWith("openstreetmap.org") || host == "osm.org" -> parseOsm(url)
            else -> coordinatesIn(decode(url))?.let { SharedLocation.Point(it) }
        }
    }

    private fun parseGeo(uri: String): SharedLocation? {
        val body = uri.substringAfter(':').removePrefix("//")
        val query = param(body, "q")
        if (query != null) {
            val decoded = decode(query)
            val match = COORDS.find(decoded)
            if (match != null && decoded.indexOf(match.value) == 0) {
                val position = toCoordinates(match) ?: return null
                val name = decoded.substringAfter('(', "").substringBeforeLast(')', "").trim()
                return SharedLocation.Point(position, name)
            }
            if (decoded.isNotBlank()) return SharedLocation.Query(decoded.trim())
        }
        val position = COORDS.find(body.substringBefore('?'))?.let(::toCoordinates) ?: return null
        if (position.latitude == 0.0 && position.longitude == 0.0) return null
        return SharedLocation.Point(position)
    }

    private fun parseGoogle(url: String): SharedLocation? {
        val decoded = decode(url)
        val name = PLACE_NAME.find(decoded)?.groupValues?.get(1)?.replace('+', ' ')?.trim().orEmpty()
        // !3d!4d es la posición del sitio; @ es el centro de la vista (menos exacto).
        PLACE_DATA.find(decoded)?.let { m -> return SharedLocation.Point(Coordinates(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()), name) }
        for (key in listOf("q", "query", "ll", "destination", "center")) {
            val value = param(url, key)?.let(::decode) ?: continue
            COORDS.find(value)?.takeIf { value.trim().startsWith(it.value) }?.let(::toCoordinates)?.let { return SharedLocation.Point(it, name) }
            if (key == "q" || key == "query" || key == "destination") return SharedLocation.Query(value.replace('+', ' ').trim())
        }
        AT_VIEW.find(decoded)?.let { m -> return SharedLocation.Point(Coordinates(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()), name) }
        return if (name.isNotEmpty()) SharedLocation.Query(name) else null
    }

    private fun parseOsm(url: String): SharedLocation? {
        val lat = param(url, "mlat")?.toDoubleOrNull()
        val lon = param(url, "mlon")?.toDoubleOrNull()
        if (lat != null && lon != null) return SharedLocation.Point(Coordinates(lat, lon))
        OSM_HASH.find(url)?.let { m -> return SharedLocation.Point(Coordinates(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())) }
        return null
    }

    private fun coordinatesIn(text: String): Coordinates? = COORDS.find(text)?.let(::toCoordinates)

    private fun toCoordinates(match: MatchResult): Coordinates? {
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return Coordinates(lat, lon)
    }

    private fun param(url: String, key: String): String? =
        Regex("""[?&#]${Regex.escape(key)}=([^&#]*)""").find(url)?.groupValues?.get(1)

    private fun decode(text: String): String = try {
        URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        text
    }

    private const val MAX_QUERY_LENGTH = 120
    private val URL_IN_TEXT = Regex("""(?:https?|geo|ge0|om)://\S+|geo:\S+""", RegexOption.IGNORE_CASE)

    /** Dos números con decimales separados por coma (con o sin espacio): "41.6563,-0.878". */
    private val COORDS = Regex("""(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)""")
    private val PLACE_DATA = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
    private val AT_VIEW = Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""")
    private val PLACE_NAME = Regex("""/place/([^/@?]+)""")
    private val OSM_HASH = Regex("""#map=\d+(?:\.\d+)?/(-?\d+\.\d+)/(-?\d+\.\d+)""")
}

/**
 * Enlaces de Organic Maps (y MAPS.ME): un carácter de zoom, 9 de posición en
 * base64 con los bits de latitud y longitud entrelazados, y el nombre con los
 * espacios como "_". Mismo algoritmo que libs/ge0/parser.cpp de Organic Maps.
 */
internal object Ge0 {
    val PREFIXES = listOf("https://omaps.app/", "om://", "http://omaps.app/", "ge0://", "http://ge0.me/", "https://ge0.me/")
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val MAX_POINT_BYTES = 10
    private const val MAX_COORD_BITS = MAX_POINT_BYTES * 3

    fun parse(rest: String): SharedLocation? {
        if (rest.length < 10) return null
        if (ALPHABET.indexOf(rest[0]) < 0) return null
        val coded = rest.substring(1, 10)
        if (rest.length > 10 && rest[10] != '/') return null
        var lat = 0
        var lon = 0
        var shift = MAX_COORD_BITS - 3
        for (c in coded) {
            val a = ALPHABET.indexOf(c)
            if (a < 0) return null
            val lat1 = ((a shr 5) and 1) shl 2 or (((a shr 3) and 1) shl 1) or ((a shr 1) and 1)
            val lon1 = ((a shr 4) and 1) shl 2 or (((a shr 2) and 1) shl 1) or (a and 1)
            lat = lat or (lat1 shl shift)
            lon = lon or (lon1 shl shift)
            shift -= 3
        }
        val remaining = 3 * (MAX_POINT_BYTES - coded.length) - 1
        if (remaining >= 0) {
            lat += 1 shl remaining
            lon += 1 shl remaining
        }
        val max = (1 shl MAX_COORD_BITS) - 1
        val latitude = lat.toDouble() / max * 180 - 90
        val longitude = lon.toDouble() / (max + 1.0) * 360.0 - 180
        val rawName = if (rest.length > 11) rest.substring(11).substringBefore('?') else ""
        val name = try {
            URLDecoder.decode(rawName.replace("+", "%2B"), "UTF-8")
        } catch (e: IllegalArgumentException) {
            rawName
        }.map { if (it == '_') ' ' else if (it == ' ') '_' else it }.joinToString("")
        return SharedLocation.Point(Coordinates(latitude, longitude), name)
    }
}
