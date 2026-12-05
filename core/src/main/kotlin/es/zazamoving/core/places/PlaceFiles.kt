package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.GeoBounds
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/** Un marcador leído de un fichero, antes de guardarlo. */
data class ImportedPlace(
    val name: String,
    val position: Coordinates,
    /** La lista de la que viene (CoMaps: el nombre de la lista); vacía si no hay. */
    val folder: String = "",
    val icon: String = SavedPlace.DEFAULT_ICON,
    val zoom: Double = SavedPlace.DEFAULT_ZOOM,
)

/**
 * Lee marcadores de GPX, KML y KMZ (lo que exportan CoMaps, Organic Maps y
 * casi cualquier app de mapas). De cada fichero sólo se quedan los puntos
 * (`wpt` en GPX, `Placemark` con `Point` en KML); las rutas y trazas se ignoran.
 */
object PlaceFiles {

    /** Por encima de esto no se lee: un fichero de marcadores pesa mucho menos. */
    const val MAX_BYTES = 20 * 1024 * 1024

    /**
     * Los marcadores del fichero, o null si no es GPX, KML ni KMZ (o no se
     * puede leer). [fileName] da la carpeta si el fichero no dice su lista.
     */
    fun read(bytes: ByteArray, fileName: String = ""): List<ImportedPlace>? {
        val baseName = fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        return if (isZip(bytes)) readKmz(bytes, baseName) else readXml(text(bytes), baseName)
    }

    private fun isZip(bytes: ByteArray) =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() && bytes[2].toInt() == 3 && bytes[3].toInt() == 4

    /** Un KMZ es un zip con uno o varios KML (CoMaps: uno por lista al exportar todas). */
    private fun readKmz(bytes: ByteArray, baseName: String): List<ImportedPlace>? {
        val documents = mutableListOf<Pair<String, String>>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory || !entry.name.endsWith(".kml", ignoreCase = true)) continue
                    // Leído a mano con tope: un zip pequeño puede descomprimir a muchísimo.
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) return null
                        out.write(buffer, 0, read)
                    }
                    documents += entry.name.substringAfterLast('/').substringBeforeLast('.') to text(out.toByteArray())
                }
            }
        } catch (_: java.io.IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (documents.isEmpty()) return null
        // Con un solo KML ("doc.kml" casi siempre) manda el nombre del fichero.
        val single = documents.size == 1
        val places = documents.map { (entryName, kml) -> readXml(kml, if (single) baseName else entryName) }
        if (places.all { it == null }) return null
        return places.flatMap { it.orEmpty() }
    }

    private fun readXml(text: String, baseName: String): List<ImportedPlace>? {
        val root = MiniXml.parse(text) ?: return null
        return when (root.name) {
            "gpx" -> readGpx(root, baseName)
            "kml" -> readKml(root, baseName)
            else -> null
        }
    }

    private fun readGpx(root: XmlElement, baseName: String): List<ImportedPlace> {
        val list = root.child("metadata")?.childText("name") ?: baseName
        return root.descendants("wpt").mapNotNull { wpt ->
            val lat = wpt.attributes["lat"]?.trim()?.toDoubleOrNull()
            val lon = wpt.attributes["lon"]?.trim()?.toDoubleOrNull()
            val position = coordinates(lat, lon) ?: return@mapNotNull null
            ImportedPlace(name = wpt.childText("name").orEmpty(), position = position, folder = list)
        }
    }

    private fun readKml(root: XmlElement, baseName: String): List<ImportedPlace> = buildList {
        fun walk(element: XmlElement, folder: String) {
            element.children.forEach { child ->
                when (child.name) {
                    // Las sueltas que exporta ZazaMoving vuelven a quedar sueltas.
                    "Document", "Folder" -> walk(child, if (isLoose(child)) "" else child.childText("name") ?: folder)
                    "Placemark" -> placemark(child, folder)?.let { add(it) }
                    else -> walk(child, folder)
                }
            }
        }
        walk(root, baseName)
    }

    private fun isLoose(element: XmlElement) =
        element.child("ExtendedData")?.descendants(PlaceExport.LOOSE_TAG)?.firstOrNull()?.ownText == "1"

    private fun placemark(placemark: XmlElement, folder: String): ImportedPlace? {
        // Sólo puntos: una traza (LineString) no es un sitio.
        val point = placemark.child("Point") ?: placemark.child("MultiGeometry")?.descendants("Point")?.firstOrNull() ?: return null
        val parts = point.childText("coordinates")?.split(',', ' ', '\n', '\t')?.filter { it.isNotBlank() } ?: return null
        val position = coordinates(lat = parts.getOrNull(1)?.toDoubleOrNull(), lon = parts.getOrNull(0)?.toDoubleOrNull()) ?: return null
        val extended = placemark.child("ExtendedData")
        // El icono propio de ZazaMoving (exportado por la app) manda; si no, el de CoMaps.
        // (`<zm:icon xmlns:zm="https://zazamoving.es/kml">`; el de CoMaps es `<mwm:icon>`.)
        val (ownIcons, otherIcons) = extended?.descendants("icon").orEmpty().partition { PlaceExport.NAMESPACE in it.attributes.values }
        val own = ownIcons.firstOrNull()?.ownText
        val icon = otherIcons.firstOrNull()?.ownText
        val scale = extended?.descendants("scale")?.firstOrNull()?.ownText?.toDoubleOrNull()
        return ImportedPlace(
            name = placemark.childText("name").orEmpty(),
            position = position,
            folder = folder,
            icon = own?.takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() || c == '_' } }
                ?: icon?.let { COMAPS_ICONS[it] } ?: SavedPlace.DEFAULT_ICON,
            zoom = scale?.takeIf { it in MIN_ZOOM..MAX_ZOOM } ?: SavedPlace.DEFAULT_ZOOM,
        )
    }

    private fun coordinates(lat: Double?, lon: Double?): Coordinates? {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return Coordinates(lat, lon)
    }

    /** UTF-8 salvo que la declaración XML diga otra cosa (algún GPX antiguo va en Latin-1). */
    private fun text(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val declared = Regex("""encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""").find(head)?.groupValues?.get(1)
        val charset = declared?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(bytes, charset).removePrefix("﻿")
    }

    private const val MIN_ZOOM = 12.0
    private const val MAX_ZOOM = 19.0

    /** Iconos de CoMaps (`<mwm:icon>`) → los de la app (claves de PlaceIcon). */
    val COMAPS_ICONS = mapOf(
        "Hotel" to "apartment",
        "Animals" to "pets",
        "Buddhism" to "temple_buddhist",
        "Building" to "business",
        "Christianity" to "church",
        "Entertainment" to "attractions",
        "Exchange" to "local_atm",
        "Food" to "restaurant",
        "Gas" to "local_gas_station",
        "Judaism" to "synagogue",
        "Medicine" to "medical_services",
        "Mountain" to "terrain",
        "Museum" to "museum",
        "Islam" to "mosque",
        "Park" to "park",
        "Parking" to "local_parking",
        "Shop" to "shopping",
        "Sights" to "photo_camera",
        "Swim" to "pool",
        "Water" to "water",
        "Bar" to "local_bar",
        "Transport" to "directions_bus",
        "Viewpoint" to "landscape",
        "Sport" to "fitness",
        "Pub" to "sports_bar",
        "Art" to "palette",
        "Bank" to "account_balance",
        "Cafe" to "local_cafe",
        "Pharmacy" to "local_pharmacy",
        "Stadium" to "stadium",
        "Theatre" to "theater_comedy",
        "ChargingStation" to "ev_station",
        "BicycleParking" to "pedal_bike",
        "BicycleParkingCovered" to "pedal_bike",
        "BicycleRental" to "pedal_bike",
        "FastFood" to "fastfood",
    )
}

/** Qué se va a guardar al importar, y qué se deja fuera, para contarlo antes. */
data class ImportPlan(
    val places: List<SavedPlace>,
    /** Carpetas que aún no existen y se crearán. */
    val newFolders: List<String>,
    /** Fuera de la zona del mapa (la app no sale de Zaragoza). */
    val outside: Int,
    /** Ya guardados (mismo nombre, a menos de [PlaceImport.SAME_PLACE_METRES]). */
    val duplicates: Int,
)

object PlaceImport {

    const val SAME_PLACE_METRES = 25.0

    /**
     * Prepara la importación: descarta lo que cae fuera de [area] y lo que ya
     * está guardado (o repetido en el propio fichero), limpia nombres y pone
     * cada sitio en la carpeta de su lista. [unnamed] es el nombre para los
     * marcadores sin nombre; [newId] da un id distinto para cada sitio.
     */
    fun plan(
        imported: List<ImportedPlace>,
        existing: List<SavedPlace>,
        existingFolders: List<String>,
        area: GeoBounds,
        unnamed: String,
        newId: (Int) -> String,
    ): ImportPlan {
        val inside = imported.filter { it.position.isInside(area) }
        val kept = mutableListOf<SavedPlace>()
        var duplicates = 0
        inside.forEach { place ->
            val name = SavedPlace.cleanName(place.name).ifEmpty { unnamed }
            val folder = SavedPlace.cleanName(place.folder)
            val alreadyThere = (existing + kept).any {
                it.name.equals(name, ignoreCase = true) && it.position.distanceTo(place.position) < SAME_PLACE_METRES
            }
            if (alreadyThere) {
                duplicates++
            } else {
                kept += SavedPlace(
                    id = newId(kept.size),
                    name = name,
                    position = place.position,
                    zoom = place.zoom,
                    icon = place.icon,
                    folder = folder,
                )
            }
        }
        val newFolders = kept.map { it.folder }.filter { it.isNotEmpty() && it !in existingFolders }.distinct()
        return ImportPlan(kept, newFolders, outside = imported.size - inside.size, duplicates = duplicates)
    }

    private fun Coordinates.isInside(area: GeoBounds) =
        latitude in area.south..area.north && longitude in area.west..area.east
}
