package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPlaceCodecTest {

    @Test
    fun `ida y vuelta conserva orden y datos`() {
        val places = listOf(
            SavedPlace("1", "Casa", Coordinates(41.6488, -0.8891), 16.5, icon = "home"),
            SavedPlace("2", "Facultad de Ciencias", Coordinates(41.6421, -0.9006), 15.0),
        )
        assertEquals(places, SavedPlaceCodec.decode(SavedPlaceCodec.encode(places)))
    }

    @Test
    fun `los separadores del nombre no rompen el formato`() {
        val place = SavedPlace("1", "Casa\tde\nla abuela", Coordinates(41.65, -0.88))
        val decoded = SavedPlaceCodec.decode(SavedPlaceCodec.encode(listOf(place)))
        assertEquals(listOf(place.copy(name = "Casa de la abuela")), decoded)
    }

    @Test
    fun `guarda carpeta y dirección, y lee el formato de antes de las carpetas`() {
        val place = SavedPlace("1", "Casa", Coordinates(41.6488, -0.8891), 16.0, "home", folder = "Familia", address = "Calle Hernán Cortés · Centro")
        assertEquals(listOf(place), SavedPlaceCodec.decode(SavedPlaceCodec.encode(listOf(place))))
        val old = SavedPlaceCodec.decode("7\t41.6\t-0.8\t15.0\twork\tTrabajo")
        assertEquals(listOf(SavedPlace("7", "Trabajo", Coordinates(41.6, -0.8), 15.0, "work")), old)
    }

    @Test
    fun `agrupa primero los sueltos y luego cada carpeta`() {
        val p = Coordinates(41.6, -0.8)
        val places = listOf(
            SavedPlace("1", "A", p, folder = "Ocio"),
            SavedPlace("2", "B", p),
            SavedPlace("3", "C", p, folder = "Trabajo"),
            SavedPlace("4", "D", p, folder = "Ocio"),
        )
        assertEquals(listOf("Ocio", "Trabajo"), places.folders())
        assertEquals(listOf("" to listOf("B"), "Ocio" to listOf("A", "D"), "Trabajo" to listOf("C")), places.byFolder().map { (f, l) -> f to l.map { it.name } })
    }

    @Test
    fun `arrastrar reordena y cambia de carpeta`() {
        val p = Coordinates(41.6, -0.8)
        val places = listOf(SavedPlace("1", "A", p), SavedPlace("2", "B", p, folder = "Ocio"), SavedPlace("3", "C", p))
        val result = PlaceEdits.reorder(places, listOf("3" to "", "1" to "Ocio", "2" to "Ocio"))
        assertEquals(listOf("C" to "", "A" to "Ocio", "B" to "Ocio"), result.map { it.name to it.folder })
    }

    @Test
    fun `carpetas vacías, renombrar, borrar y ordenar`() {
        val p = Coordinates(41.6, -0.8)
        val places = listOf(SavedPlace("1", "A", p, folder = "Ocio"), SavedPlace("2", "B", p, folder = "Viejo"))
        val saved = FolderCodec.decode(FolderCodec.encode(listOf(PlaceFolder("Vacía", "star"), PlaceFolder("Ocio"))))
        val folders = FolderCodec.merge(saved, places)
        assertEquals(listOf("Vacía", "Ocio", "Viejo"), folders.map { it.name })
        assertEquals("star", folders.first().icon)
        // Las vacías no salen al agrupar, pero sí mandan en el orden.
        assertEquals(listOf("Ocio", "Viejo"), places.byFolder(folders.map { it.name }).map { it.first })

        val (renamed, renamedPlaces) = PlaceEdits.renameFolder(folders, places, "Viejo", "Ocio")
        assertEquals(listOf("Vacía", "Ocio"), renamed.map { it.name })
        assertEquals(listOf("Ocio", "Ocio"), renamedPlaces.map { it.folder })

        val (deleted, loose) = PlaceEdits.deleteFolder(folders, places, "Ocio")
        assertEquals(listOf("Vacía", "Viejo"), deleted.map { it.name })
        assertEquals("", loose.first().folder)

        assertEquals(listOf("Viejo", "Vacía", "Ocio"), PlaceEdits.orderFolders(folders, listOf("Viejo")).map { it.name }.let { listOf(it[0]) + it.drop(1) })
    }

    @Test
    fun `lee el formato antiguo sin icono`() {
        val decoded = SavedPlaceCodec.decode("7\t41.6\t-0.8\t15.0\tTrabajo")
        assertEquals(listOf(SavedPlace("7", "Trabajo", Coordinates(41.6, -0.8), 15.0, SavedPlace.DEFAULT_ICON)), decoded)
    }

    @Test
    fun `descarta líneas ilegibles y acepta texto vacío`() {
        assertTrue(SavedPlaceCodec.decode(null).isEmpty())
        assertTrue(SavedPlaceCodec.decode("").isEmpty())
        val decoded = SavedPlaceCodec.decode("basura\n1\t41.6\t-0.8\t16.0\tBien\n2\t999\t0\t16\tMal")
        assertEquals(listOf("Bien"), decoded.map { it.name })
    }
}
