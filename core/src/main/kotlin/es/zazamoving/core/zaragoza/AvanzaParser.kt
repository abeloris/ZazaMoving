package es.zazamoving.core.zaragoza

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalSource
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Lee la página de tiempos de Avanza (`frm_esquemaparadatime.php?poste=N`).
 *
 * Es HTML, no una API: una tabla cuyas filas tienen celdas
 * `<td class="digital">` con LÍNEA, DESTINO, MIN y un icono de accesibilidad.
 * Se usa sólo como respaldo de la API municipal.
 */
object AvanzaParser {

    fun parse(apiId: String, html: String): Outcome<StopArrivals> {
        if (!html.contains("POSTE", ignoreCase = true) && !html.contains("digital")) {
            return Outcome.Failure(DataError.MalformedResponse("la página de Avanza no tiene la tabla esperada"))
        }
        val arrivals = ROW.findAll(html).mapNotNull { row ->
            val cells = CELL.findAll(row.groupValues[1]).map { it.groupValues[1] }.toList()
            if (cells.size < 3) return@mapNotNull null
            val line = stripTags(cells[0])
            if (line.isEmpty()) return@mapNotNull null
            Arrival(
                line = line,
                destination = ZaragozaParser.cleanDestination(stripTags(cells[1])),
                estimate = ArrivalText.parse(stripTags(cells[2])),
                accessible = cells.getOrNull(3)?.let { it.contains("Accesible", ignoreCase = true) },
            )
        }.toList()
        return Outcome.Success(
            StopArrivals(StopKey(TransportMode.BUS, apiId), arrivals, emptyList(), ArrivalSource.AVANZA_WEB),
        )
    }

    private val ROW = Regex("""<tr[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CELL = Regex(
        """<td[^>]*class="digital"[^>]*>(.*?)</td>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val TAG = Regex("""<[^>]*>""")
    private val SPACES = Regex("""\s+""")

    private fun stripTags(cell: String): String =
        SPACES.replace(TAG.replace(cell, " ").replace("&nbsp;", " ").replace("&amp;", "&"), " ").trim()

    /**
     * Avanza declara `charset=iso-8859-1` en la cabecera pero sirve UTF-8
     * con BOM. Se intenta UTF-8 estricto y, si falla, Latin-1.
     */
    fun decode(bytes: ByteArray): String {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        val withoutBom = if (hasBom) bytes.copyOfRange(3, bytes.size) else bytes
        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(withoutBom))
                .toString()
        } catch (e: CharacterCodingException) {
            String(withoutBom, StandardCharsets.ISO_8859_1)
        }
    }
}
