package es.zazamoving.core.geo

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.tan

/** Un rectángulo geográfico. */
data class GeoBounds(val north: Double, val east: Double, val south: Double, val west: Double) {
    operator fun contains(point: Coordinates): Boolean =
        point.latitude in south..north && point.longitude in west..east
}

/** Hasta dónde puede alejarse la cámara y por dónde puede moverse su centro. */
data class CameraLimits(val minZoom: Double, val targetBounds: GeoBounds)

/**
 * Mantiene la **pantalla entera** dentro de un área, no sólo el centro.
 *
 * MapLibre para Android sólo sabe limitar el centro de la cámara, así que al
 * alejarse se vería el vacío de fuera del mapa. Aquí se calcula, para un
 * tamaño de pantalla y un zoom:
 * - el zoom mínimo al que el área todavía cubre la pantalla entera;
 * - el área por la que puede moverse el centro: la de partida, encogida media
 *   pantalla por cada lado (en el zoom mínimo se reduce a un punto: Zaragoza
 *   entera, centrada). Con [overscroll] se deja asomar esa fracción de la
 *   pantalla fuera del área, para poder llevar las esquinas hacia el centro.
 *
 * Las cuentas van en Mercator normalizado (0..1), como dibuja MapLibre, con un
 * mundo de 512 · 2^zoom unidades de pantalla (dp).
 */
object ScreenBounds {
    private const val TILE_SIZE = 512.0

    fun limits(
        area: GeoBounds,
        screenWidthDp: Double,
        screenHeightDp: Double,
        zoom: Double,
        floorZoom: Double,
        overscroll: Double = 0.0,
    ): CameraLimits {
        val x0 = x(area.west)
        val x1 = x(area.east)
        val y0 = y(area.north)
        val y1 = y(area.south)
        // El zoom al que el área llena justo la pantalla, en ancho y en alto.
        val cover = max(log2(screenWidthDp / ((x1 - x0) * TILE_SIZE)), log2(screenHeightDp / ((y1 - y0) * TILE_SIZE)))
        val minZoom = max(cover, floorZoom)
        val world = TILE_SIZE * Math.pow(2.0, max(zoom, minZoom))
        val keep = (0.5 - overscroll.coerceIn(0.0, 0.5))
        val halfX = screenWidthDp * keep / world
        val halfY = screenHeightDp * keep / world
        val (cx0, cx1) = shrink(x0, x1, halfX)
        val (cy0, cy1) = shrink(y0, y1, halfY)
        return CameraLimits(
            minZoom = minZoom,
            targetBounds = GeoBounds(north = lat(cy0), east = lon(cx1), south = lat(cy1), west = lon(cx0)),
        )
    }

    /** Encoge [a]..[b] por [margin] a cada lado; si no cabe, se queda en el punto medio. */
    private fun shrink(a: Double, b: Double, margin: Double): Pair<Double, Double> {
        val lo = a + margin
        val hi = b - margin
        if (lo < hi) return lo to hi
        val mid = (a + b) / 2
        // Un rango no vacío: MapLibre no acepta límites de tamaño cero.
        return (mid - EPSILON) to (mid + EPSILON)
    }

    private const val EPSILON = 1e-9

    private fun x(lon: Double) = (lon + 180) / 360
    private fun y(lat: Double) = (1 - ln(tan(PI / 4 + Math.toRadians(lat) / 2)) / PI) / 2
    private fun lon(x: Double) = x * 360 - 180
    private fun lat(y: Double) = Math.toDegrees(2 * atan(exp((1 - 2 * y) * PI)) - PI / 2)
}
