package es.zazamoving.core.navigation

import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import java.text.Normalizer

/**
 * Esperando en la parada: los próximos pasos en tiempo real de la línea del
 * viaje. Así da igual si el bus de la hora prevista ya se fue o va tarde: se
 * ve cuándo pasa el siguiente de verdad, y ése es el que hay que coger.
 */
data class LiveDepartures(
    val legIndex: Int,
    /** Minutos de los próximos (0 = en la parada o llegando), ordenados. */
    val minutes: List<Int>,
)

object Departures {
    /** Los dos o tres próximos de [line] hacia [headsign], en minutos. */
    fun forLine(arrivals: List<Arrival>, line: String?, headsign: String?, max: Int = 3): List<Int> {
        val wanted = normalizeLine(line ?: return emptyList())
        val ofLine = arrivals.filter { normalizeLine(it.line) == wanted }
        // En una parada con los dos sentidos, el que va hacia donde vamos (si se reconoce).
        val words = significantWords(headsign.orEmpty())
        val sameWay = if (words.isEmpty()) ofLine else ofLine.filter { significantWords(it.destination).any { word -> word in words } }
        val chosen = sameWay.ifEmpty { ofLine }
        return chosen.mapNotNull { minutesOf(it.estimate) }.sorted().take(max)
    }

    private fun minutesOf(estimate: ArrivalEstimate): Int? = when (estimate) {
        ArrivalEstimate.AtStop -> 0
        is ArrivalEstimate.InMinutes -> estimate.minutes
        is ArrivalEstimate.NoEstimate -> null
    }

    /** "L1", "l 1" y "1" son la misma línea; "Ci1" y "CI1" también. */
    fun normalizeLine(line: String): String = line.uppercase().filter { it.isLetterOrDigit() }.removePrefix("L").trimStart('0')

    private val stopWords = setOf("DE", "DEL", "LA", "LAS", "LOS", "EL", "AV", "AVDA", "AVENIDA", "PLAZA", "PZA", "CALLE", "PASEO", "Y")

    private fun significantWords(text: String): Set<String> =
        Normalizer.normalize(text.uppercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .split(Regex("[^A-Z0-9]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .toSet()
}
