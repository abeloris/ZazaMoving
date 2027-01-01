package es.zazamoving.data.network

import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.share.SharedLocation
import es.zazamoving.core.share.SharedLocationParser
import es.zazamoving.data.places.PlacePoint
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Convierte lo que otra app comparte (enlace de Google Maps u Organic Maps,
 * `geo:`, coordenadas o una dirección) en un punto del mapa.
 */
class SharedLocationResolver(client: OkHttpClient, private val journeys: JourneyRemoteSource) {

    /** Sin seguir redirecciones: se leen a mano para sacar las coordenadas del destino. */
    private val noRedirects = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun resolve(text: String, near: Coordinates, fallbackName: String): PlacePoint? {
        var parsed = SharedLocationParser.parse(text) ?: return null
        val label = (parsed as? SharedLocation.Point)?.name.orEmpty()
        repeat(MAX_REDIRECTS) {
            val pending = parsed as? SharedLocation.NeedsRedirect ?: return@repeat
            val next = redirectOf(pending.url) ?: return null
            parsed = SharedLocationParser.parseUrl(next) ?: return null
        }
        return when (val found = parsed) {
            is SharedLocation.Point -> PlacePoint(found.name.ifEmpty { label.ifEmpty { fallbackName } }, "", found.position)
            is SharedLocation.Query -> searchFirst(found.text, near)
            is SharedLocation.NeedsRedirect -> null
        }
    }

    private suspend fun searchFirst(query: String, near: Coordinates): PlacePoint? =
        when (val result = journeys.searchPlaces(query, near)) {
            is Outcome.Success -> result.value.firstOrNull()?.let { PlacePoint(it.name, it.detail, it.position, osmRef = it.osmRef) }
            is Outcome.Failure -> null
        }

    /** A dónde lleva un enlace corto (cabecera Location), o null. */
    private suspend fun redirectOf(url: String): String? = withContext(Dispatchers.IO) {
        try {
            noRedirects.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                response.header("Location")?.let { location -> response.request.url.resolve(location)?.toString() }
            }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}
