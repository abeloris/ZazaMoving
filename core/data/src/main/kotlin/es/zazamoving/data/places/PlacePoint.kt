package es.zazamoving.data.places

import android.os.Bundle
import es.zazamoving.core.geo.Coordinates

/**
 * Un punto elegido por el usuario: una dirección, una parada, una ubicación
 * guardada o "mi ubicación" (que no tiene posición fija: se resuelve al usarla).
 */
data class PlacePoint(
    val name: String,
    val detail: String,
    val position: Coordinates?,
    val isMyLocation: Boolean = false,
    /** Si es una ubicación ya guardada, su id (y entonces no se ofrece "Guardar"). */
    val savedId: String? = null,
    /** Su elemento en OpenStreetMap, si salió del buscador ("node/123"): para "Más info". */
    val osmRef: String? = null,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_NAME, name)
        putString(KEY_DETAIL, detail)
        position?.let {
            putDouble(KEY_LAT, it.latitude)
            putDouble(KEY_LON, it.longitude)
        }
        putBoolean(KEY_MINE, isMyLocation)
        putString(KEY_SAVED, savedId)
        putString(KEY_OSM, osmRef)
    }

    companion object {
        private const val KEY_NAME = "name"
        private const val KEY_DETAIL = "detail"
        private const val KEY_LAT = "lat"
        private const val KEY_LON = "lon"
        private const val KEY_MINE = "mine"
        private const val KEY_SAVED = "saved"
        private const val KEY_OSM = "osm"

        /**
         * La dirección que se guarda con un sitio: nombre y detalle tal como
         * vinieron del buscador o de Photon ("Calle Hernán Cortés · Centro").
         * Sin el texto provisional de un punto aún sin nombre ni "mi ubicación".
         */
        fun addressOf(point: PlacePoint, placeholder: String): String =
            if (point.isMyLocation || point.savedId != null) {
                ""
            } else {
                listOf(point.name, point.detail).filter { it.isNotBlank() && it != placeholder }.distinct().joinToString(" · ")
            }

        fun fromBundle(bundle: Bundle): PlacePoint {
            val lat = bundle.getDouble(KEY_LAT, Double.NaN)
            val lon = bundle.getDouble(KEY_LON, Double.NaN)
            return PlacePoint(
                name = bundle.getString(KEY_NAME).orEmpty(),
                detail = bundle.getString(KEY_DETAIL).orEmpty(),
                position = if (lat.isNaN() || lon.isNaN()) null else Coordinates(lat, lon),
                isMyLocation = bundle.getBoolean(KEY_MINE),
                savedId = bundle.getString(KEY_SAVED),
                osmRef = bundle.getString(KEY_OSM),
            )
        }

        fun myLocation(label: String) = PlacePoint(label, "", null, isMyLocation = true)
    }
}
