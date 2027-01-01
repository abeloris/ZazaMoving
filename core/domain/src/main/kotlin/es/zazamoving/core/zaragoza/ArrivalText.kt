package es.zazamoving.core.zaragoza

import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.core.transport.ArrivalEstimate

/**
 * Interpreta el texto de un tiempo de llegada tal como lo escriben Avanza y el
 * portal: "7 minutos.", "1 minuto.", "En la parada.", "Sin estimacin."
 * (sic, sin la ó por un problema de codificación de origen).
 */
object ArrivalText {
    private val MINUTES = Regex("""(\d+)\s*min""")

    fun parse(raw: String): ArrivalEstimate {
        val text = TextNormalizer.normalize(raw)
        MINUTES.find(text)?.let { return ArrivalEstimate.InMinutes(it.groupValues[1].toInt()) }
        if (text.contains("parada") || text.contains("llegando") || text.contains("inminente")) {
            return ArrivalEstimate.AtStop
        }
        // Un número a secas también vale ("5").
        text.trim().trimEnd('.').toIntOrNull()?.let { return ArrivalEstimate.InMinutes(it) }
        return ArrivalEstimate.NoEstimate(raw.trim())
    }
}
