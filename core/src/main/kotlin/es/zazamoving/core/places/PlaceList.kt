package es.zazamoving.core.places

import es.zazamoving.core.search.TextNormalizer

/** Una fila de la lista de ubicaciones del mapa. */
sealed interface PlaceListRow {
    /** Cabecera de carpeta: se toca para abrirla o cerrarla. */
    data class Folder(val name: String, val count: Int, val open: Boolean) : PlaceListRow

    /** Un sitio; [folder] sólo se da al buscar (para saber de qué carpeta es). */
    data class Place(val place: SavedPlace, val folder: String = "") : PlaceListRow
}

/**
 * Las filas de la lista de ubicaciones que abre el botón de marcador del mapa,
 * pensada para que con cientos de sitios siga siendo cómoda:
 * - sin buscar: primero los sueltos y luego las carpetas, que se abren y
 *   cierran (con muchos sitios empiezan cerradas);
 * - buscando: los sitios cuyo nombre o carpeta contiene todas las palabras,
 *   sin tildes, en una sola lista.
 */
object PlaceList {

    /** A partir de aquí las carpetas empiezan cerradas. */
    const val COLLAPSE_FROM = 15

    /** A partir de aquí se enseña el buscador. */
    const val SEARCH_FROM = 10

    /** Carpetas abiertas al abrir la lista: todas si hay pocos sitios, ninguna si hay muchos. */
    fun initiallyOpen(places: List<SavedPlace>): Set<String> =
        if (places.size < COLLAPSE_FROM) places.map { it.folder }.filter { it.isNotEmpty() }.toSet() else emptySet()

    fun rows(
        places: List<SavedPlace>,
        folderOrder: List<String>,
        openFolders: Set<String>,
        query: String = "",
    ): List<PlaceListRow> {
        val terms = TextNormalizer.normalize(query).split(' ').filter { it.isNotEmpty() }
        if (terms.isNotEmpty()) {
            return places.byFolder(folderOrder).flatMap { (folder, inFolder) ->
                inFolder.filter { place ->
                    val text = TextNormalizer.normalize("${place.name} $folder")
                    terms.all { it in text }
                }.map { PlaceListRow.Place(it, folder) }
            }
        }
        return places.byFolder(folderOrder).flatMap { (folder, inFolder) ->
            if (folder.isEmpty()) {
                inFolder.map { PlaceListRow.Place(it) }
            } else {
                val open = folder in openFolders
                listOf(PlaceListRow.Folder(folder, inFolder.size, open)) + if (open) inFolder.map { PlaceListRow.Place(it) } else emptyList()
            }
        }
    }
}
