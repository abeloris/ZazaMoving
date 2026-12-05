package es.zazamoving.core.places

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.GeoBounds
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceFilesTest {

    // Como los exporta CoMaps (libs/kml/serdes_gpx.cpp): la lista en metadata, CDATA y color.
    private val gpx = """
        <?xml version="1.0"?>
        <gpx version="1.1" creator="CoMaps" xmlns="http://www.topografix.com/GPX/1/1" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
        <metadata>
          <name><![CDATA[Zaragoza & alrededores]]></name>
        </metadata>
        <wpt lat="41.6563" lon="-0.8780">
          <name><![CDATA[Plaza del Pilar]]></name>
          <extensions><xsi:gpx><color>#FF00FF00</color></xsi:gpx></extensions>
        </wpt>
        <wpt lat="41.6421" lon="-0.9006"><name>Facultad &amp; Ciencias</name></wpt>
        <trk><name>Una ruta</name><trkseg><trkpt lat="41.65" lon="-0.88"/></trkseg></trk>
        </gpx>
    """.trimIndent()

    // Como los exporta CoMaps (libs/kml/serdes.cpp): lista en Document, icono y escala en ExtendedData.
    private fun kml(list: String, vararg placemarks: String) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">
        <Document>
          <Style id="placemark-red"><IconStyle><Icon><href>https://comaps.at/placemarks/placemark-red.png</href></Icon></IconStyle></Style>
          <name>$list</name>
          <visibility>1</visibility>
          ${placemarks.joinToString("\n")}
        </Document>
        </kml>
    """.trimIndent()

    private fun placemark(name: String, lon: Double, lat: Double, icon: String? = null, scale: Int? = null) = """
        <Placemark>
          <name>$name</name>
          <styleUrl>#placemark-red</styleUrl>
          <Point><coordinates>$lon,$lat</coordinates></Point>
          <ExtendedData xmlns:mwm="https://comaps.app">
            <mwm:name><mwm:lang code="default">$name</mwm:lang></mwm:name>
            ${scale?.let { "<mwm:scale>$it</mwm:scale>" }.orEmpty()}
            ${icon?.let { "<mwm:icon>$it</mwm:icon>" }.orEmpty()}
            <mwm:visibility>1</mwm:visibility>
          </ExtendedData>
        </Placemark>
    """.trimIndent()

    private val track = """
        <Placemark><name>Paseo</name><LineString><coordinates>-0.88,41.65 -0.87,41.66</coordinates></LineString></Placemark>
    """.trimIndent()

    @Test
    fun `GPX de CoMaps - puntos con su lista, sin las rutas`() {
        val places = PlaceFiles.read(gpx.toByteArray(), "lista.gpx")!!
        assertEquals(listOf("Plaza del Pilar", "Facultad & Ciencias"), places.map { it.name })
        assertEquals(setOf("Zaragoza & alrededores"), places.map { it.folder }.toSet())
        assertEquals(Coordinates(41.6563, -0.8780), places[0].position)
    }

    @Test
    fun `KML de CoMaps - lista, icono y zoom, y las trazas no son sitios`() {
        val text = kml("Bares", placemark("El Tubo", -0.8790, 41.6530, icon = "Bar", scale = 17), placemark("Sin icono", -0.88, 41.65), track)
        val places = PlaceFiles.read(text.toByteArray(), "x.kml")!!
        assertEquals(2, places.size)
        assertEquals(ImportedPlace("El Tubo", Coordinates(41.6530, -0.8790), "Bares", "local_bar", 17.0), places[0])
        assertEquals(SavedPlace.DEFAULT_ICON, places[1].icon)
        assertEquals(SavedPlace.DEFAULT_ZOOM, places[1].zoom, 0.0)
    }

    @Test
    fun `KMZ con una lista por KML, y con uno solo manda el nombre del fichero si no hay lista`() {
        val two = zip(
            "Bares.kml" to kml("Bares", placemark("El Tubo", -0.879, 41.653)),
            "Parques.kml" to kml("Parques", placemark("Parque Grande", -0.899, 41.636, icon = "Park")),
            "files/icono.png" to "no es kml",
        )
        val places = PlaceFiles.read(two, "todo.kmz")!!
        assertEquals(listOf("Bares" to "El Tubo", "Parques" to "Parque Grande"), places.map { it.folder to it.name })
        assertEquals("park", places[1].icon)

        val noName = """<kml><Document>${placemark("Casa", -0.88, 41.65)}</Document></kml>"""
        assertEquals("Mis sitios", PlaceFiles.read(zip("doc.kml" to noName), "Mis sitios.kmz")!!.single().folder)
    }

    @Test
    fun `carpetas de Google Earth dentro del documento`() {
        val text = """<kml><Document><name>Viaje</name><Folder><name>Comer</name>${placemark("Casa Pascualillo", -0.879, 41.653)}</Folder></Document></kml>"""
        assertEquals("Comer", PlaceFiles.read(text.toByteArray())!!.single().folder)
    }

    @Test
    fun `lo que no es GPX ni KML no se lee y las coordenadas malas se saltan`() {
        assertNull(PlaceFiles.read("hola".toByteArray()))
        assertNull(PlaceFiles.read("""<html><body/></html>""".toByteArray()))
        assertNull(PlaceFiles.read(zip("leeme.txt" to "nada")))
        val bad = """<gpx><wpt lat="200" lon="0"><name>a</name></wpt><wpt lat="x" lon="1"/><wpt lat="41.65" lon="-0.88"/></gpx>"""
        assertEquals(1, PlaceFiles.read(bad.toByteArray())!!.size)
    }

    @Test
    fun `no expande entidades del DOCTYPE`() {
        val text = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY x SYSTEM "file:///etc/passwd">]><gpx><wpt lat="41.65" lon="-0.88"><name>&x;</name></wpt></gpx>"""
        assertEquals("&x;", PlaceFiles.read(text.toByteArray())!!.single().name)
    }

    @Test
    fun `Latin-1 declarado y BOM`() {
        val latin = """<?xml version="1.0" encoding="ISO-8859-1"?><gpx><wpt lat="41.65" lon="-0.88"><name>Café Niño</name></wpt></gpx>"""
        assertEquals("Café Niño", PlaceFiles.read(latin.toByteArray(Charsets.ISO_8859_1))!!.single().name)
        val bom = "﻿<gpx><wpt lat=\"41.65\" lon=\"-0.88\"><name>Ñ</name></wpt></gpx>"
        assertEquals("Ñ", PlaceFiles.read(bom.toByteArray())!!.single().name)
    }

    @Test
    fun `un KMZ que descomprime demasiado no se lee`() {
        val huge = "<kml>" + " ".repeat(PlaceFiles.MAX_BYTES + 10) + "</kml>"
        assertNull(PlaceFiles.read(zip("doc.kml" to huge)))
    }

    private val zaragoza = GeoBounds(north = 41.714955, east = -0.786982, south = 41.581231, west = -0.998425)

    @Test
    fun `plan - fuera de Zaragoza y repetidos no entran, y se cuentan`() {
        val existing = listOf(SavedPlace("a", "Casa", Coordinates(41.6500, -0.8800), folder = "Familia"))
        val imported = listOf(
            ImportedPlace("casa", Coordinates(41.65005, -0.88005), "Lista"), // ya guardado
            ImportedPlace("Pilar", Coordinates(41.6563, -0.8780), "Lista"),
            ImportedPlace("Pilar", Coordinates(41.6563, -0.8780), "Lista"), // repetido en el fichero
            ImportedPlace("", Coordinates(41.64, -0.90), ""),
            ImportedPlace("Viena", Coordinates(48.2098, 16.3760), "Lista"),
        )
        val plan = PlaceImport.plan(imported, existing, listOf("Familia"), zaragoza, unnamed = "Sitio") { "n$it" }
        assertEquals(listOf("Pilar", "Sitio"), plan.places.map { it.name })
        assertEquals(listOf("n0", "n1"), plan.places.map { it.id })
        assertEquals(listOf("Lista", ""), plan.places.map { it.folder })
        assertEquals(listOf("Lista"), plan.newFolders)
        assertEquals(1, plan.outside)
        assertEquals(2, plan.duplicates)
    }

    @Test
    fun `los iconos de CoMaps van a iconos que existen en la app`() {
        // Claves de PlaceIcon (app); si alguna cambia, este test lo avisa.
        val appKeys = setOf(
            "apartment", "pets", "temple_buddhist", "business", "church", "attractions", "local_atm", "restaurant",
            "local_gas_station", "synagogue", "medical_services", "terrain", "museum", "mosque", "park", "local_parking",
            "shopping", "photo_camera", "pool", "water", "local_bar", "directions_bus", "landscape", "fitness",
            "sports_bar", "palette", "account_balance", "local_cafe", "local_pharmacy", "stadium", "theater_comedy",
            "ev_station", "pedal_bike", "fastfood",
        )
        assertTrue(PlaceFiles.COMAPS_ICONS.values.all { it in appKeys })
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
