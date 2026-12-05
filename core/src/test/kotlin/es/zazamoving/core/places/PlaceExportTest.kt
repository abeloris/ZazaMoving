package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceExportTest {

    private val places = listOf(
        SavedPlace("1", "Casa", Coordinates(41.6488, -0.8891), 16.0, "home"),
        SavedPlace("2", "El Tubo", Coordinates(41.6530, -0.8790), 17.0, "local_bar", folder = "Bares"),
        SavedPlace("3", "Raro ]]> <&>", Coordinates(41.64, -0.90), 15.0, "pedal_bike", folder = "Bares/Copas"),
    )

    @Test
    fun `un KML por carpeta, con nombres de fichero validos`() {
        val names = ZipInputStream(ByteArrayInputStream(PlaceExport.kmz(places))).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name }.toList()
        }
        assertEquals(listOf("ZazaMoving.kml", "Bares.kml", "Bares_Copas.kml"), names)
    }

    @Test
    fun `exportar e importar devuelve lo mismo, sueltas incluidas`() {
        val back = PlaceFiles.read(PlaceExport.kmz(places), "copia.kmz")!!
        assertEquals(
            places.map { ImportedPlace(it.name, it.position, it.folder, it.icon, it.zoom) },
            back,
        )
    }

    @Test
    fun `lleva el icono y el zoom de CoMaps`() {
        val kml = PlaceExport.kml("Bares", places.subList(1, 2))
        assertTrue("<mwm:icon>Bar</mwm:icon>" in kml)
        assertTrue("<mwm:scale>17</mwm:scale>" in kml)
    }

    @Test
    fun `borrar carpeta con sus sitios y deshacer una importacion`() {
        val folders = listOf(PlaceFolder("Bares"), PlaceFolder("Bares/Copas"), PlaceFolder("Familia"))
        val (f1, p1) = PlaceEdits.deleteFolderWithPlaces(folders, places, "Bares")
        assertEquals(listOf("Bares/Copas", "Familia"), f1.map { it.name })
        assertEquals(listOf("1", "3"), p1.map { it.id })

        // Se importaron 2 y 3: sus carpetas, creadas al importar, quedan vacías y se quitan.
        val (f2, p2) = PlaceEdits.undoImport(folders, places, setOf("2", "3"), createdFolders = listOf("Bares", "Bares/Copas"))
        assertEquals(listOf("Familia"), f2.map { it.name })
        assertEquals(listOf("1"), p2.map { it.id })

        // Una carpeta creada al importar en la que luego se ha metido otro sitio no se quita.
        val moved = places + SavedPlace("4", "Otro", Coordinates(41.65, -0.88), folder = "Bares")
        val (f3, _) = PlaceEdits.undoImport(folders, moved, setOf("2", "3"), createdFolders = listOf("Bares", "Bares/Copas"))
        assertEquals(listOf("Bares", "Familia"), f3.map { it.name })
    }
}
