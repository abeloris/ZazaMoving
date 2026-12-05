package es.zazamoving.core.share

import es.zazamoving.core.geo.Coordinates
import java.net.URLEncoder
import java.util.Locale

/**
 * Enlaces para ver más de un sitio fuera de la app: ZazaMoving sirve para
 * moverse; horarios, reseñas o teléfono se miran en apps hechas para eso.
 * Ninguno necesita clave ni cuenta.
 */
object PlaceLinks {

    /**
     * `geo:` estándar: Android ofrece todas las apps de mapas instaladas
     * (Google Maps, Organic Maps, OsmAnd…). La etiqueta va entre paréntesis.
     */
    fun geoUri(position: Coordinates, name: String): String {
        val coords = coords(position)
        val label = name.trim().takeIf { it.isNotEmpty() }?.let { "(" + encode(it) + ")" }.orEmpty()
        return "geo:$coords?q=$coords$label"
    }

    /**
     * Google Maps (URL oficial "Maps URLs", sin clave). Con nombre se busca
     * "nombre, dirección, Zaragoza", que abre la ficha del comercio; sin
     * nombre, el punto exacto.
     */
    fun googleMaps(position: Coordinates, name: String, address: String): String {
        val query = searchText(name, address) ?: coords(position)
        return "https://www.google.com/maps/search/?api=1&query=" + encode(query)
    }

    /** La ficha en OpenStreetMap (horario, web, teléfono si los tiene) o, sin id, el punto. */
    fun openStreetMap(position: Coordinates, osmRef: String?): String =
        if (osmRef != null) {
            "https://www.openstreetmap.org/$osmRef"
        } else {
            val (lat, lon) = coords(position).split(',')
            "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=18/$lat/$lon"
        }

    /** Qué buscar en internet: "nombre dirección Zaragoza" (null si no hay nombre útil). */
    fun searchText(name: String, address: String): String? {
        val cleanName = name.trim().takeIf { it.isNotEmpty() } ?: return null
        val parts = listOf(cleanName) + address.split(" · ").map { it.trim() }.filter { it.isNotEmpty() && it != cleanName } + "Zaragoza"
        return parts.distinct().joinToString(", ")
    }

    /** Texto para compartir: nombre, enlace a OpenStreetMap (lo abre cualquiera) y coordenadas. */
    fun shareText(position: Coordinates, name: String): String = listOfNotNull(
        name.trim().takeIf { it.isNotEmpty() },
        openStreetMap(position, null),
        coords(position),
    ).joinToString("\n")

    private fun coords(position: Coordinates): String =
        String.format(Locale.ROOT, "%.6f,%.6f", position.latitude, position.longitude)

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
