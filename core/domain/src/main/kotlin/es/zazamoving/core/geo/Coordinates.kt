package es.zazamoving.core.geo

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Un punto WGS84. La API de Zaragoza da GeoJSON, es decir `[lon, lat]`. */
data class Coordinates(val latitude: Double, val longitude: Double) {

    /** Distancia de gran círculo en metros (haversine). */
    fun distanceTo(other: Coordinates): Double {
        val dLat = Math.toRadians(other.latitude - latitude)
        val dLon = Math.toRadians(other.longitude - longitude)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a))
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_008.8

        /** Plaza del Pilar: encuadre por defecto del mapa. */
        val ZARAGOZA_CENTRE = Coordinates(41.6563, -0.8780)

        fun fromGeoJson(coordinates: List<Double>): Coordinates? =
            if (coordinates.size >= 2) Coordinates(latitude = coordinates[1], longitude = coordinates[0]) else null
    }
}
