package es.zazamoving.data

import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.Poi
import es.zazamoving.core.geocode.PoiDetails
import es.zazamoving.core.geocode.Pois
import es.zazamoving.data.network.getText
import es.zazamoving.data.network.logIfUnreadable
import okhttp3.OkHttpClient
import kotlin.math.floor

/**
 * Comercios y sitios de OpenStreetMap para enseñarlos, discretos, con mucho
 * zoom. Se piden por celdas de ~300 m (al parar el mapa, nunca mientras se
 * mueve) y se guardan en memoria: volver a una zona no vuelve a la red. Los
 * detalles (horario, teléfono) sólo al tocar uno.
 */
class PoiRepository(private val client: OkHttpClient) {

    private val cells = object : LinkedHashMap<Pair<Int, Int>, List<Poi>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, List<Poi>>?) = size > MAX_CELLS
    }
    private val details = HashMap<String, PoiDetails>()

    /** Los sitios de la celda de [centre] y de sus vecinas ya leídas. Null si falla la red. */
    suspend fun around(centre: Coordinates): List<Poi>? {
        val cell = cellOf(centre)
        val cached = synchronized(cells) { cells[cell] }
        if (cached == null) {
            val middle = Coordinates((cell.first + 0.5) * CELL_DEGREES, (cell.second + 0.5) * CELL_DEGREES / LON_FACTOR)
            val url = Pois.nearbyUrl(middle, RADIUS_KM)
            val fetched = when (val body = client.getText(url)) {
                is Outcome.Success -> (Pois.parseNearby(body.value).logIfUnreadable(url) as? Outcome.Success)?.value
                is Outcome.Failure -> null
            } ?: return null
            synchronized(cells) { cells[cell] = fetched }
        }
        return synchronized(cells) {
            (-1..1).flatMap { dy -> (-1..1).mapNotNull { dx -> cells[cell.first + dy to cell.second + dx] } }.flatten().distinctBy { it.osmRef }
        }
    }

    suspend fun details(osmRef: String): PoiDetails? {
        synchronized(details) { details[osmRef] }?.let { return it }
        val url = Pois.detailsUrl(osmRef) ?: return null
        val body = (client.getText(url) as? Outcome.Success)?.value ?: return null
        val parsed = (Pois.parseDetails(body).logIfUnreadable(url) as? Outcome.Success)?.value ?: return null
        synchronized(details) { details[osmRef] = parsed }
        return parsed
    }

    private fun cellOf(at: Coordinates) =
        floor(at.latitude / CELL_DEGREES).toInt() to floor(at.longitude * LON_FACTOR / CELL_DEGREES).toInt()

    private companion object {
        /** ~300 m de lado (en longitud se corrige por la latitud de Zaragoza). */
        const val CELL_DEGREES = 0.0027
        const val LON_FACTOR = 0.747
        const val RADIUS_KM = 0.25
        const val MAX_CELLS = 40
    }
}
