package es.zazamoving.core.places

/**
 * Lector de XML mínimo para los ficheros de marcadores (GPX y KML). Sin
 * dependencias, para que `:core` siga sin Android, y sin cargar nada externo:
 * ignora DOCTYPE y entidades que no sean las cinco básicas o numéricas.
 * Es tolerante: una etiqueta mal cerrada no tira el fichero entero.
 */
internal class XmlElement(
    /** Nombre sin prefijo de espacio de nombres (`mwm:icon` → `icon`). */
    val name: String,
    val attributes: Map<String, String>,
) {
    val children = mutableListOf<XmlElement>()
    private val text = StringBuilder()

    fun appendText(value: String) {
        text.append(value)
    }

    /** El texto propio (sin el de los hijos), sin espacios a los lados. */
    val ownText: String get() = text.toString().trim()

    fun child(name: String): XmlElement? = children.firstOrNull { it.name == name }

    fun childText(name: String): String? = child(name)?.ownText?.takeIf { it.isNotEmpty() }

    /** Todos los descendientes con ese nombre, en orden del documento. */
    fun descendants(name: String): List<XmlElement> = buildList {
        fun walk(element: XmlElement) {
            element.children.forEach { child ->
                if (child.name == name) add(child)
                walk(child)
            }
        }
        walk(this@XmlElement)
    }
}

internal object MiniXml {

    /** El elemento raíz, o null si no hay ninguno. */
    fun parse(text: String): XmlElement? {
        val root = XmlElement("#document", emptyMap())
        val stack = ArrayDeque<XmlElement>().apply { addLast(root) }
        var i = 0
        val n = text.length
        while (i < n) {
            val lt = text.indexOf('<', i)
            if (lt < 0) {
                stack.last().appendText(decode(text.substring(i)))
                break
            }
            if (lt > i) stack.last().appendText(decode(text.substring(i, lt)))
            i = when {
                text.startsWith("<!--", lt) -> skipPast(text, lt, "-->")
                text.startsWith("<![CDATA[", lt) -> {
                    val end = text.indexOf("]]>", lt + 9).let { if (it < 0) n else it }
                    stack.last().appendText(text.substring(lt + 9, end))
                    minOf(n, end + 3)
                }
                text.startsWith("<?", lt) -> skipPast(text, lt, "?>")
                text.startsWith("<!", lt) -> skipDeclaration(text, lt)
                text.startsWith("</", lt) -> {
                    val end = text.indexOf('>', lt).let { if (it < 0) n else it }
                    val name = localName(text.substring(lt + 2, end).trim())
                    // Cierra hasta su apertura; si no está abierta, se ignora.
                    if (stack.drop(1).any { it.name == name }) {
                        while (stack.size > 1) if (stack.removeLast().name == name) break
                    }
                    minOf(n, end + 1)
                }
                else -> {
                    val end = tagEnd(text, lt)
                    val body = text.substring(lt + 1, end)
                    val selfClosing = body.endsWith("/")
                    val element = openTag(if (selfClosing) body.dropLast(1) else body)
                    if (element != null) {
                        stack.last().children += element
                        if (!selfClosing) stack.addLast(element)
                    }
                    minOf(n, end + 1)
                }
            }
        }
        return root.children.firstOrNull()
    }

    private fun skipPast(text: String, from: Int, marker: String): Int =
        text.indexOf(marker, from).let { if (it < 0) text.length else it + marker.length }

    /** `<!DOCTYPE …>`, con su posible subconjunto interno `[ … ]`: se salta sin leerlo. */
    private fun skipDeclaration(text: String, from: Int): Int {
        var depth = 0
        var i = from + 2
        while (i < text.length) {
            when (text[i]) {
                '[' -> depth++
                ']' -> depth--
                '>' -> if (depth <= 0) return i + 1
            }
            i++
        }
        return text.length
    }

    /** El `>` que cierra la etiqueta, sin contar los que vayan dentro de comillas. */
    private fun tagEnd(text: String, from: Int): Int {
        var quote = 0.toChar()
        var i = from + 1
        while (i < text.length) {
            val c = text[i]
            if (quote != 0.toChar()) {
                if (c == quote) quote = 0.toChar()
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i
            }
            i++
        }
        return text.length
    }

    private val ATTRIBUTE = Regex("""([^\s=]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    private fun openTag(body: String): XmlElement? {
        val trimmed = body.trim()
        val nameEnd = trimmed.indexOfFirst { it.isWhitespace() }.let { if (it < 0) trimmed.length else it }
        val name = localName(trimmed.substring(0, nameEnd))
        if (name.isEmpty()) return null
        val attributes = ATTRIBUTE.findAll(trimmed.substring(nameEnd)).associate { match ->
            localName(match.groupValues[1]) to decode(match.groups[2]?.value ?: match.groupValues[3])
        }
        return XmlElement(name, attributes)
    }

    private fun localName(raw: String): String = raw.substringAfter(':')

    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|lt|gt|amp|quot|apos);""")

    private fun decode(raw: String): String {
        if ('&' !in raw) return raw
        return ENTITY.replace(raw) { match ->
            val entity = match.groupValues[1]
            when {
                entity == "lt" -> "<"
                entity == "gt" -> ">"
                entity == "amp" -> "&"
                entity == "quot" -> "\""
                entity == "apos" -> "'"
                else -> {
                    val code = if (entity.startsWith("#x")) entity.drop(2).toIntOrNull(16) else entity.drop(1).toIntOrNull()
                    if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
                }
            }
        }
    }
}
