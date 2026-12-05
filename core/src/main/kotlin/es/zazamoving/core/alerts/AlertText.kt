package es.zazamoving.core.alerts

/** Limpieza de textos de avisos: HTML a texto plano y líneas de bus nombradas. */
object AlertText {

    private val BLOCK_END = Regex("""(?i)<\s*(br|/p|/li|/h\d|/div|/tr)\b[^>]*>""")
    private val LIST_ITEM = Regex("""(?i)<\s*li\b[^>]*>""")
    private val TAG = Regex("""<[^>]*>""")
    private val SPACES = Regex("""[ \t ]+""")
    private val BLANK_LINES = Regex("""\n\s*\n+""")
    private val NUMERIC_ENTITY = Regex("""&#(x?)([0-9a-fA-F]+);""")
    private val NAMED_ENTITIES = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&quot;" to "\"", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">",
        "&aacute;" to "á", "&eacute;" to "é", "&iacute;" to "í", "&oacute;" to "ó", "&uacute;" to "ú",
        "&Aacute;" to "Á", "&Eacute;" to "É", "&Iacute;" to "Í", "&Oacute;" to "Ó", "&Uacute;" to "Ú",
        "&ntilde;" to "ñ", "&Ntilde;" to "Ñ", "&uuml;" to "ü", "&ordm;" to "º", "&ordf;" to "ª",
        "&hellip;" to "…", "&ndash;" to "–", "&mdash;" to "—", "&laquo;" to "«", "&raquo;" to "»",
    )

    /** HTML a texto: párrafos y viñetas en líneas, sin etiquetas ni entidades, sin líneas en blanco de más. */
    fun fromHtml(html: String): String {
        val withBreaks = LIST_ITEM.replace(BLOCK_END.replace(html, "\n"), "\n• ")
        return decodeEntities(TAG.replace(withBreaks, ""))
            .lines()
            .joinToString("\n") { SPACES.replace(it, " ").trim() }
            .replace(BLANK_LINES, "\n")
            .trim()
    }

    fun decodeEntities(text: String): String {
        var result = NUMERIC_ENTITY.replace(text) { match ->
            val code = match.groupValues[2].toIntOrNull(if (match.groupValues[1].isEmpty()) 10 else 16)
            code?.let { String(Character.toChars(it)) } ?: match.value
        }
        NAMED_ENTITIES.forEach { (entity, value) -> result = result.replace(entity, value) }
        return result
    }

    // "Líneas 32, 35, 36 y 39", "Posible línea afectada: 32 y 35", "la L.36", "LÍNEAS 22 y 32".
    private val LINE_LIST = Regex(
        """(?:\b[lL][íiÍI][nN][eE][aA][sS]?(?:\s+[aA][fF][eE][cC][tT][aA][dD][aA][sS]?)?|\bL\.)\s*:?\s*""" +
            """((?:$TOKEN)(?:\s*(?:,|\by\b|\be\b|/)\s*(?:$TOKEN))*)""",
    )
    private val SINGLE = Regex(TOKEN)

    /**
     * Líneas que nombra un texto, en orden y sin repetir. Si se da
     * [knownLines] (las de los postes), sólo se aceptan ésas: así un número
     * suelto que no es una línea no cuela.
     */
    fun lines(text: String, knownLines: Set<String> = emptySet()): List<String> {
        val found = LINE_LIST.findAll(text)
            .flatMap { SINGLE.findAll(it.groupValues[1]).map { token -> token.value } }
            .map(::normalizeLine)
            .distinct()
            .toList()
        if (knownLines.isEmpty()) return found
        val byKey = knownLines.associateBy { it.uppercase() }
        return found.mapNotNull { byKey[it.uppercase()] }
    }

    /** "ci1" → "Ci1", "n4" → "N4", "032" → "32". */
    private fun normalizeLine(token: String): String = when {
        token.all { it.isDigit() } -> token.trimStart('0').ifEmpty { "0" }
        token.startsWith("ci", ignoreCase = true) -> "Ci" + token.drop(2)
        else -> token.uppercase()
    }
}

/** Un nombre de línea: 21–60, 101–605, N1–N7, C1, C4, Ci1–Ci4, CE, CEM. */
private const val TOKEN = """(?:[Cc][Ii]\d|[CNcn]\d{1,2}|\d{2,3}|CEM|CE)\b"""
