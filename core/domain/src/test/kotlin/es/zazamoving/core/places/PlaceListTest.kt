package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceListTest {

    private fun place(id: String, name: String, folder: String = "") = SavedPlace(id, name, Coordinates(41.65, -0.88), folder = folder)

    private val places = listOf(
        place("1", "Casa"),
        place("2", "El Tubo", "Bares"),
        place("3", "Café Levante", "Bares"),
        place("4", "Parque Grande", "Parques"),
    )

    @Test
    fun `sueltos primero y carpetas cerradas con su número`() {
        val rows = PlaceList.rows(places, listOf("Parques", "Bares"), openFolders = emptySet())
        assertEquals(
            listOf(PlaceListRow.Place(places[0]), PlaceListRow.Folder("Parques", 1, false), PlaceListRow.Folder("Bares", 2, false)),
            rows,
        )
    }

    @Test
    fun `una carpeta abierta enseña sus sitios debajo`() {
        val rows = PlaceList.rows(places, emptyList(), openFolders = setOf("Bares"))
        assertEquals(
            listOf("Casa", "Bares", "El Tubo", "Café Levante", "Parques"),
            rows.map { if (it is PlaceListRow.Place) it.place.name else (it as PlaceListRow.Folder).name },
        )
    }

    @Test
    fun `al buscar, lista plana sin tildes por nombre o carpeta`() {
        assertEquals(listOf("3"), PlaceList.rows(places, emptyList(), emptySet(), "cafe").map { (it as PlaceListRow.Place).place.id })
        val bares = PlaceList.rows(places, emptyList(), emptySet(), "bares")
        assertEquals(listOf("2", "3"), bares.map { (it as PlaceListRow.Place).place.id })
        assertTrue(bares.all { (it as PlaceListRow.Place).folder == "Bares" })
        assertEquals(listOf("4"), PlaceList.rows(places, emptyList(), emptySet(), "PARQUE gran").map { (it as PlaceListRow.Place).place.id })
        assertTrue(PlaceList.rows(places, emptyList(), emptySet(), "zzz").isEmpty())
    }

    @Test
    fun `con pocos sitios las carpetas empiezan abiertas y con muchos cerradas`() {
        assertEquals(setOf("Bares", "Parques"), PlaceList.initiallyOpen(places))
        val many = (1..PlaceList.COLLAPSE_FROM).map { place("$it", "Sitio $it", "Lista") }
        assertTrue(PlaceList.initiallyOpen(many).isEmpty())
    }
}
