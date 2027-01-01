package es.zazamoving.feature.favourites

import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.PlaceListRow
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.search.TextNormalizer

/** Una fila de la lista de ubicaciones. */
sealed interface PlaceRow {
    /** Clave estable de la fila: la animación de arrastre la necesita. */
    val key: String

    /** [folder]: la carpeta, solo en los resultados de búsqueda. */
    data class Place(val place: SavedPlace, val folder: String = "") : PlaceRow {
        override val key get() = "p:" + place.id
    }

    data class Folder(val folder: PlaceFolder, val count: Int, val expanded: Boolean) : PlaceRow {
        override val key get() = "f:" + folder.name
        val name: String get() = folder.name
    }

    /** Hueco de una carpeta vacía, para poder soltar ahí. */
    data class EmptyFolder(val folder: String) : PlaceRow {
        override val key get() = "e:$folder"
    }
}

/** Si al buscar hay texto de verdad (sin espacios ni tildes de más). */
fun isSearching(query: String): Boolean = TextNormalizer.normalize(query).isNotEmpty()

/**
 * Las filas según los datos: con búsqueda, solo los sitios que coinciden (sin carpetas);
 * si no, los sueltos y luego cada carpeta con su título (también las vacías, para poder
 * arrastrar a ellas). Las carpetas salen abiertas con pocos sitios y cerradas con muchos;
 * [toggled] son las que el usuario ha cambiado, y al arrastrar una carpeta se pliegan todas.
 */
fun placeRows(
    places: List<SavedPlace>,
    folders: List<PlaceFolder>,
    query: String,
    toggled: Set<String>,
    allCollapsed: Boolean,
): List<PlaceRow> = buildList {
    if (isSearching(query)) {
        PlaceList.rows(places, folders.map { it.name }, emptySet(), query).forEach { row ->
            if (row is PlaceListRow.Place) add(PlaceRow.Place(row.place, row.folder))
        }
        return@buildList
    }
    val openByDefault = places.size < PlaceList.COLLAPSE_FROM
    places.filter { it.folder.isEmpty() }.forEach { add(PlaceRow.Place(it)) }
    folders.forEach { folder ->
        val inside = places.filter { it.folder == folder.name }
        val expanded = !allCollapsed && (openByDefault != (folder.name in toggled))
        add(PlaceRow.Folder(folder, inside.size, expanded))
        if (expanded) {
            if (inside.isEmpty()) add(PlaceRow.EmptyFolder(folder.name))
            inside.forEach { add(PlaceRow.Place(it)) }
        }
    }
}

/** Grupo de cada fila: "" las sueltas, el nombre de la carpeta las de dentro (y su cabecera). */
fun List<PlaceRow>.groupOf(index: Int): String = when (val row = this[index]) {
    is PlaceRow.Folder -> row.name
    is PlaceRow.EmptyFolder -> row.folder
    is PlaceRow.Place -> (index downTo 0).firstNotNullOfOrNull { (this[it] as? PlaceRow.Folder)?.name } ?: ""
}

/** Tras soltar una ubicación: todos los ids en orden con la carpeta bajo la que han quedado. */
fun List<PlaceRow>.placeOrder(): List<Pair<String, String>> {
    var folder = ""
    return mapNotNull { row ->
        when (row) {
            is PlaceRow.Folder -> {
                folder = row.name
                null
            }
            is PlaceRow.Place -> row.place.id to folder
            is PlaceRow.EmptyFolder -> null
        }
    }
}

/**
 * Si la fila [dragged] puede caer sobre la que está en [to]: una carpeta solo se cambia de
 * sitio con otras carpetas; una ubicación, por cualquier fila salvo encima de la primera
 * carpeta cuando va la primera (no hay dónde quedarse suelta).
 */
fun List<PlaceRow>.canDrop(dragged: PlaceRow, to: Int): Boolean {
    val target = getOrNull(to) ?: return false
    return when (dragged) {
        is PlaceRow.Folder -> target is PlaceRow.Folder
        else -> !(to == 0 && target is PlaceRow.Folder)
    }
}
