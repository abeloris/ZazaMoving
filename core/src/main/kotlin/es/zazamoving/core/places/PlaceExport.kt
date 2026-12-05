package es.zazamoving.core.places

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exporta ubicaciones a KMZ: un KML por carpeta, como el "exportar todas" de
 * CoMaps, que al importarlo crea una lista por cada KML. Las sueltas van en
 * un KML marcado como tal, para que ZazaMoving las vuelva a dejar sueltas.
 * Sirve de copia de seguridad (se lee con [PlaceFiles]) y para llevarlas a
 * CoMaps u Organic Maps (lleva sus iconos y su zoom).
 */
object PlaceExport {

    /** Nombre de la lista de las sueltas en otras apps (en ZazaMoving vuelven sueltas). */
    const val LOOSE_LIST = "ZazaMoving"

    /** Marca de "sueltas" en el KML (ExtendedData del Document). */
    internal const val LOOSE_TAG = "loose"
    internal const val NAMESPACE = "https://zazamoving.es/kml"

    fun kmz(places: List<SavedPlace>, folderOrder: List<String> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream()
        val usedNames = mutableSetOf<String>()
        ZipOutputStream(out).use { zip ->
            places.byFolder(folderOrder).forEach { (folder, inFolder) ->
                zip.putNextEntry(ZipEntry(fileName(folder.ifEmpty { LOOSE_LIST }, usedNames)))
                zip.write(kml(folder, inFolder).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Un documento KML con [places]; [folder] vacío = las sueltas. */
    fun kml(folder: String, places: List<SavedPlace>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n")
        append("  <name>").append(cdata(folder.ifEmpty { LOOSE_LIST })).append("</name>\n")
        if (folder.isEmpty()) {
            append("  <ExtendedData xmlns:zm=\"$NAMESPACE\"><zm:$LOOSE_TAG>1</zm:$LOOSE_TAG></ExtendedData>\n")
        }
        places.forEach { place ->
            append("  <Placemark>\n")
            append("    <name>").append(cdata(place.name)).append("</name>\n")
            if (place.address.isNotEmpty()) append("    <description>").append(cdata(place.address)).append("</description>\n")
            append("    <Point><coordinates>")
                .append(place.position.longitude).append(',').append(place.position.latitude)
                .append("</coordinates></Point>\n")
            append("    <ExtendedData xmlns:mwm=\"https://comaps.app\">\n")
            append("      <mwm:scale>").append(place.zoom.toInt()).append("</mwm:scale>\n")
            ICON_TO_COMAPS[place.icon]?.let { append("      <mwm:icon>").append(it).append("</mwm:icon>\n") }
            append("      <zm:icon xmlns:zm=\"$NAMESPACE\">").append(place.icon).append("</zm:icon>\n")
            append("    </ExtendedData>\n")
            append("  </Placemark>\n")
        }
        append("</Document>\n</kml>\n")
    }

    /** CDATA sin romperse si el texto lleva "]]>". */
    private fun cdata(text: String) = "<![CDATA[" + text.replace("]]>", "]]]]><![CDATA[>") + "]]>"

    /** Nombre de fichero válido y único dentro del zip. */
    private fun fileName(list: String, used: MutableSet<String>): String {
        val base = list.replace(Regex("""[\\/:*?"<>|\x00-\x1F]"""), "_").trim().ifEmpty { "lista" }.take(60)
        var name = "$base.kml"
        var n = 2
        while (!used.add(name.lowercase())) name = "$base ($n).kml".also { n++ }
        return name
    }

    /** El primero de CoMaps para cada icono nuestro (al revés que [PlaceFiles.COMAPS_ICONS]). */
    private val ICON_TO_COMAPS: Map<String, String> =
        PlaceFiles.COMAPS_ICONS.entries.groupBy({ it.value }, { it.key }).mapValues { it.value.first() }
}
