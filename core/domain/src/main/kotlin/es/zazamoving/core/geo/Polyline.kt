package es.zazamoving.core.geo

/**
 * Decodifica una polilínea en el formato de Google, que es el que devuelve
 * MOTIS. La [precision] es el número de decimales (5 de Google, 6 en la API
 * v2+ de MOTIS, 7 en la v1).
 */
object Polyline {
    fun decode(encoded: String, precision: Int): List<Coordinates> {
        val factor = Math.pow(10.0, precision.toDouble())
        val points = ArrayList<Coordinates>(encoded.length / 4)
        var index = 0
        var lat = 0L
        var lon = 0L
        while (index < encoded.length) {
            val dLat = next(encoded, index).also { index = it.second }.first
            if (index > encoded.length) break
            val dLon = next(encoded, index).also { index = it.second }.first
            lat += dLat
            lon += dLon
            points += Coordinates(lat / factor, lon / factor)
        }
        return points
    }

    /** Lee un valor con signo; devuelve el valor y la posición siguiente. */
    private fun next(encoded: String, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var index = start
        while (index < encoded.length) {
            val b = encoded[index++].code - 63
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) return (if (result and 1L != 0L) (result shr 1).inv() else result shr 1) to index
        }
        return 0L to encoded.length + 1
    }
}
