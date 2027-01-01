package es.zazamoving.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenBoundsTest {
    private val zaragoza = GeoBounds(north = 41.714955, east = -0.786982, south = 41.581231, west = -0.998425)

    @Test
    fun `sabe si un punto está dentro del área`() {
        assertTrue(Coordinates(41.6488, -0.8891) in zaragoza) // Plaza del Pilar
        assertFalse(Coordinates(40.4168, -3.7038) in zaragoza) // Madrid
        assertFalse(Coordinates(41.65, -0.70) in zaragoza) // al este, fuera del mapa
    }

    @Test
    fun `el zoom mínimo hace que Zaragoza llene la pantalla`() {
        val limits = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 5.0, floorZoom = 10.5)
        // En un móvil alto manda la altura: hacia 11,6.
        assertEquals(11.6, limits.minZoom, 0.2)
    }

    @Test
    fun `en el zoom mínimo el centro queda fijo en el medio`() {
        val limits = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 5.0, floorZoom = 10.5)
        val b = limits.targetBounds
        assertTrue(b.north - b.south < 0.01)
        assertEquals((zaragoza.north + zaragoza.south) / 2, (b.north + b.south) / 2, 0.01)
    }

    @Test
    fun `de cerca el centro puede ir casi hasta el borde, pero no del todo`() {
        val b = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 16.0, floorZoom = 10.5).targetBounds
        assertTrue(b.west > zaragoza.west && b.west - zaragoza.west < 0.01)
        assertTrue(b.north < zaragoza.north && zaragoza.north - b.north < 0.01)
    }

    @Test
    fun `con margen el centro se acerca más a los bordes`() {
        val strict = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 13.0, floorZoom = 10.5).targetBounds
        val loose = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 13.0, floorZoom = 10.5, overscroll = 0.3).targetBounds
        assertTrue(loose.west < strict.west && loose.east > strict.east)
        assertTrue(loose.north > strict.north && loose.south < strict.south)
        // Pero el centro nunca sale del área.
        assertTrue(loose.west > zaragoza.west && loose.north < zaragoza.north)
    }

    @Test
    fun `con margen, en el zoom mínimo se puede mover un poco`() {
        val b = ScreenBounds.limits(zaragoza, 411.0, 800.0, zoom = 5.0, floorZoom = 10.5, overscroll = 0.3).targetBounds
        assertTrue(b.north - b.south > 0.01)
    }
}
