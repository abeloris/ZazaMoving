package es.zazamoving.core.geo

import kotlin.math.cos
import kotlin.math.hypot

/** Dónde cae un punto respecto a un trazado. */
data class Projection(
    /** Distancia del punto al trazado, en metros. */
    val offsetMeters: Double,
    /** Metros recorridos por el trazado hasta el pie del punto. */
    val alongMeters: Double,
    /** Longitud total del trazado. */
    val lengthMeters: Double,
    /** El punto del trazado más cercano. */
    val nearest: Coordinates,
    /** Índice del tramo (entre [index] e [index]+1) donde cae. */
    val index: Int,
) {
    val remainingMeters: Double get() = (lengthMeters - alongMeters).coerceAtLeast(0.0)
}

/**
 * Proyección de un punto sobre una polilínea, con una aproximación plana
 * local: en una ciudad el error es de centímetros.
 */
object PolylineProjection {
    private const val METERS_PER_DEGREE = 111_320.0

    fun project(shape: List<Coordinates>, point: Coordinates): Projection? {
        if (shape.isEmpty()) return null
        if (shape.size == 1) {
            val d = shape[0].distanceTo(point)
            return Projection(d, 0.0, 0.0, shape[0], 0)
        }
        val kx = METERS_PER_DEGREE * cos(Math.toRadians(point.latitude))
        val ky = METERS_PER_DEGREE
        fun x(c: Coordinates) = (c.longitude - point.longitude) * kx
        fun y(c: Coordinates) = (c.latitude - point.latitude) * ky

        var best: Projection? = null
        var walked = 0.0
        for (i in 0 until shape.size - 1) {
            val a = shape[i]
            val b = shape[i + 1]
            val ax = x(a)
            val ay = y(a)
            val dx = x(b) - ax
            val dy = y(b) - ay
            val segment = hypot(dx, dy)
            val t = if (segment == 0.0) 0.0 else ((-ax * dx - ay * dy) / (segment * segment)).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val offset = hypot(px, py)
            if (best == null || offset < best.offsetMeters) {
                val nearest = Coordinates(point.latitude + py / ky, point.longitude + px / kx)
                best = Projection(offset, walked + t * segment, 0.0, nearest, i)
            }
            walked += segment
        }
        return best?.copy(lengthMeters = walked)
    }

    /** Longitud de una polilínea en metros. */
    fun length(shape: List<Coordinates>): Double =
        shape.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) }

    /** El trazado hasta [alongMeters] (para recortar una ruta al desviarla). */
    fun cut(shape: List<Coordinates>, alongMeters: Double): List<Coordinates> {
        if (shape.size < 2) return shape
        val out = mutableListOf(shape[0])
        var walked = 0.0
        for ((a, b) in shape.zipWithNext()) {
            val segment = a.distanceTo(b)
            if (walked + segment >= alongMeters) {
                val t = if (segment == 0.0) 0.0 else (alongMeters - walked) / segment
                out += Coordinates(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t)
                return out
            }
            out += b
            walked += segment
        }
        return out
    }
}
