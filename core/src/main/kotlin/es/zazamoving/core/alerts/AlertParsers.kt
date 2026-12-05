package es.zazamoving.core.alerts

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.lenientJson
import es.zazamoving.core.zaragoza.ZaragozaParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * "Alteraciones del servicio" de Avanza: el RSS de esa categoría de su web
 * (WordPress). Cada entrada es un desvío, un corte o una lista de
 * manifestaciones; las líneas afectadas se sacan del texto.
 */
object AvanzaAlertsParser {

    private val ITEM = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val CDATA = Regex("""<!\[CDATA\[(.*?)]]>""", RegexOption.DOT_MATCHES_ALL)

    /** El pie que WordPress añade a cada entrada del RSS. */
    private val FOOTER = Regex("""\s*La entrada .{0,200}? apareció primero en .*$""", RegexOption.DOT_MATCHES_ALL)

    fun parse(xml: String, knownLines: Set<String> = emptySet()): Outcome<List<ServiceAlert>> {
        if (!xml.contains("<rss") && !xml.contains("<channel")) {
            return Outcome.Failure(DataError.MalformedResponse("el RSS de Avanza no es RSS"))
        }
        val alerts = ITEM.findAll(xml).mapNotNull { match ->
            val item = match.groupValues[1]
            val link = tag(item, "link")?.trim()
            val title = tag(item, "title")?.let { AlertText.decodeEntities(it).trim() }
            if (title.isNullOrEmpty()) return@mapNotNull null
            val html = tag(item, "content:encoded") ?: tag(item, "description").orEmpty()
            val body = FOOTER.replace(AlertText.fromHtml(html), "").trim()
            ServiceAlert(
                id = "bus:" + (tag(item, "guid")?.trim() ?: link ?: title),
                source = AlertSource.BUS,
                title = title,
                body = body,
                lines = AlertText.lines("$title\n$body", knownLines),
                url = link,
                publishedAt = tag(item, "pubDate")?.let(::parseRfc1123),
            )
        }.toList()
        return Outcome.Success(alerts)
    }

    private fun tag(item: String, name: String): String? {
        val raw = Regex("""<$name(?:\s[^>]*)?>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)
            ?: return null
        return CDATA.replace(raw) { it.groupValues[1] }
    }

    private fun parseRfc1123(text: String): Long? = try {
        ZonedDateTime.parse(text.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }
}

/**
 * Incidencias del tranvía: los mensajes de los paneles de parada que no
 * empiezan por "." (los que sí, son textos fijos de publicidad y teléfono).
 * Un mismo mensaje suele salir en varias paradas: se junta en un aviso.
 */
object TramAlertsParser {

    @Serializable
    private data class Page(val result: List<TramStop> = emptyList())

    @Serializable
    private data class TramStop(val title: String? = null, val mensajes: List<String> = emptyList())

    fun parse(body: String): Outcome<List<ServiceAlert>> = try {
        val root = lenientJson.parseToJsonElement(body)
        if (root !is JsonObject || root["result"] == null) {
            Outcome.Failure(DataError.MalformedResponse("listado del tranvía sin resultados"))
        } else {
            val page = lenientJson.decodeFromJsonElement(Page.serializer(), root)
            val byMessage = LinkedHashMap<String, MutableList<String>>()
            page.result.forEach { stop ->
                stop.mensajes.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(".") }.forEach { message ->
                    byMessage.getOrPut(message) { mutableListOf() } += ZaragozaParser.prettifyUpperCase(stop.title.orEmpty())
                }
            }
            Outcome.Success(
                byMessage.map { (message, stops) ->
                    val text = sentenceCase(message)
                    ServiceAlert(
                        id = "tram:" + message.hashCode().toUInt().toString(16),
                        source = AlertSource.TRAM,
                        title = text,
                        body = "",
                        lines = listOf("L1"),
                        stops = stops.filter { it.isNotEmpty() }.distinct(),
                        url = "https://www.tranviasdezaragoza.es/incidencias/",
                    )
                },
            )
        }
    } catch (e: IllegalArgumentException) {
        Outcome.Failure(DataError.MalformedResponse(e.message ?: "listado del tranvía ilegible"))
    }

    /** Los paneles escriben en mayúsculas: "SERVICIO INTERRUMPIDO" → "Servicio interrumpido". */
    private fun sentenceCase(text: String): String {
        if (text.any { it.isLowerCase() }) return text
        val lower = text.lowercase()
        return lower.replaceFirstChar { it.titlecase() }
            .replace(Regex("""\b(l1|tr)\b""")) { it.value.uppercase() }
    }
}
