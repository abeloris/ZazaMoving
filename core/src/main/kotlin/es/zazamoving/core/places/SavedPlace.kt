package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates

/** Un punto del mapa que el usuario ha guardado para volver a él de un toque. */
data class SavedPlace(
    val id: String,
    val name: String,
    val position: Coordinates,
    val zoom: Double = DEFAULT_ZOOM,
    /** Clave del icono elegido ("home", "work"…); la capa Android la traduce a un dibujo. */
    val icon: String = DEFAULT_ICON,
    /** Carpeta en la que está ("Trabajo"); vacía = suelta, fuera de carpetas. */
    val folder: String = "",
    /** Calle y barrio del sitio ("Calle Hernán Cortés · Centro"), si se sabe. */
    val address: String = "",
) {
    companion object {
        const val DEFAULT_ZOOM = 16.0
        const val DEFAULT_ICON = "bookmark"
        const val MAX_NAME_LENGTH = 40

        /** Quita saltos de línea y tabuladores (son los separadores) y recorta. */
        fun cleanName(raw: String): String =
            raw.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_NAME_LENGTH)

        fun cleanAddress(raw: String): String =
            raw.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_ADDRESS_LENGTH)

        const val MAX_ADDRESS_LENGTH = 120
    }
}

/** Una carpeta de ubicaciones, con su icono (clave de icono; "folder" = el de carpeta). */
data class PlaceFolder(val name: String, val icon: String = DEFAULT_ICON) {
    companion object {
        const val DEFAULT_ICON = "folder"
    }
}

/**
 * Las carpetas en orden: primero las de [order] (la lista guardada, que puede
 * tener carpetas vacías) y luego las que sólo salen en los sitios.
 */
fun List<SavedPlace>.folders(order: List<String> = emptyList()): List<String> =
    (order + map { it.folder }).filter { it.isNotEmpty() }.distinct()

/**
 * Los sitios agrupados para enseñarlos: primero los sueltos y luego cada
 * carpeta en el orden de [order], cada sitio en su orden. Sin carpetas vacías.
 */
fun List<SavedPlace>.byFolder(order: List<String> = emptyList()): List<Pair<String, List<SavedPlace>>> {
    val groups = groupBy { it.folder }
    return buildList {
        groups[""]?.let { add("" to it) }
        folders(order).forEach { name -> groups[name]?.let { add(name to it) } }
    }
}

/** La lista de carpetas en DataStore: una línea `nombre \t icono`, en orden. */
object FolderCodec {
    fun encode(folders: List<PlaceFolder>): String =
        folders.joinToString("\n") { "${SavedPlace.cleanName(it.name)}\t${it.icon.filter { c -> c.isLetterOrDigit() || c == '_' }}" }

    fun decode(text: String?): List<PlaceFolder> =
        text.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 2 || parts[0].isBlank()) null else PlaceFolder(parts[0], parts[1].ifEmpty { PlaceFolder.DEFAULT_ICON })
        }.distinctBy { it.name }.toList()

    /** Las guardadas más las que sólo salen en algún sitio (datos de antes de que hubiera lista). */
    fun merge(saved: List<PlaceFolder>, places: List<SavedPlace>): List<PlaceFolder> =
        saved + places.map { it.folder }.filter { it.isNotEmpty() && saved.none { f -> f.name == it } }.distinct().map { PlaceFolder(it) }
}

/**
 * Operaciones sobre sitios y carpetas, puras para poder probarlas. Las carpetas
 * se identifican por su nombre.
 */
object PlaceEdits {
    /**
     * Nuevo orden tras arrastrar: [order] son los ids en el orden de la lista y
     * la carpeta en la que ha quedado cada uno. Los que no salgan se quedan al final.
     */
    fun reorder(places: List<SavedPlace>, order: List<Pair<String, String>>): List<SavedPlace> {
        val byId = places.associateBy { it.id }
        val moved = order.mapNotNull { (id, folder) -> byId[id]?.copy(folder = folder) }
        val seen = moved.map { it.id }.toSet()
        return moved + places.filter { it.id !in seen }
    }

    fun renameFolder(folders: List<PlaceFolder>, places: List<SavedPlace>, old: String, new: String): Pair<List<PlaceFolder>, List<SavedPlace>> {
        val clean = SavedPlace.cleanName(new)
        if (clean.isEmpty() || clean == old) return folders to places
        // Si ya hay una carpeta con ese nombre, se juntan.
        val renamed = if (folders.any { it.name == clean }) {
            folders.filterNot { it.name == old }
        } else {
            folders.map { if (it.name == old) it.copy(name = clean) else it }
        }
        return renamed to places.map { if (it.folder == old) it.copy(folder = clean) else it }
    }

    /** Borra la carpeta y todos sus sitios. */
    fun deleteFolderWithPlaces(folders: List<PlaceFolder>, places: List<SavedPlace>, name: String): Pair<List<PlaceFolder>, List<SavedPlace>> =
        folders.filterNot { it.name == name } to places.filterNot { it.folder == name }

    /**
     * Deshace una importación: quita los sitios [ids] y, de [createdFolders],
     * las carpetas que se hayan quedado vacías.
     */
    fun undoImport(folders: List<PlaceFolder>, places: List<SavedPlace>, ids: Set<String>, createdFolders: List<String>): Pair<List<PlaceFolder>, List<SavedPlace>> {
        val kept = places.filterNot { it.id in ids }
        val stillUsed = kept.map { it.folder }.toSet()
        return folders.filterNot { it.name in createdFolders && it.name !in stillUsed } to kept
    }

    /** Borra la carpeta; sus sitios no se borran, quedan sueltos. */
    fun deleteFolder(folders: List<PlaceFolder>, places: List<SavedPlace>, name: String): Pair<List<PlaceFolder>, List<SavedPlace>> =
        folders.filterNot { it.name == name } to places.map { if (it.folder == name) it.copy(folder = "") else it }

    fun orderFolders(folders: List<PlaceFolder>, names: List<String>): List<PlaceFolder> {
        val byName = folders.associateBy { it.name }
        val ordered = names.distinct().mapNotNull { byName[it] }
        return ordered + folders.filter { it !in ordered }
    }
}

/**
 * Serializa la lista en un único texto para DataStore: una línea por lugar,
 * `id \t lat \t lon \t zoom \t icono \t carpeta \t dirección \t nombre`.
 * El nombre va el último porque es texto libre. Se siguen leyendo las líneas
 * antiguas: sin carpeta ni dirección (seis campos) y sin icono (cinco). Las
 * ilegibles se descartan en vez de romper la lista.
 */
object SavedPlaceCodec {

    fun encode(places: List<SavedPlace>): String = places.joinToString("\n") { place ->
        listOf(
            place.id,
            place.position.latitude.toString(),
            place.position.longitude.toString(),
            place.zoom.toString(),
            place.icon.filter { it.isLetterOrDigit() || it == '_' }.ifEmpty { SavedPlace.DEFAULT_ICON },
            SavedPlace.cleanName(place.folder),
            SavedPlace.cleanAddress(place.address),
            SavedPlace.cleanName(place.name),
        ).joinToString("\t")
    }

    fun decode(text: String?): List<SavedPlace> =
        text.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split('\t', limit = 8)
            if (parts.size != 5 && parts.size != 6 && parts.size != 8) return@mapNotNull null
            val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val lon = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            val zoom = parts[3].toDoubleOrNull() ?: SavedPlace.DEFAULT_ZOOM
            if (parts[0].isBlank() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            val icon = if (parts.size >= 6) parts[4] else SavedPlace.DEFAULT_ICON
            val folder = if (parts.size == 8) parts[5] else ""
            val address = if (parts.size == 8) parts[6] else ""
            SavedPlace(parts[0], parts.last(), Coordinates(lat, lon), zoom, icon, folder, address)
        }.toList()
}
