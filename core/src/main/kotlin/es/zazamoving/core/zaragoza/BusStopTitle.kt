package es.zazamoving.core.zaragoza

/**
 * El portal mete número, nombre y líneas en un único título:
 * `(688) P. Reyes De Aragón N.º 24 Líneas: 58` o
 * `(544) Av. Juan Pablo Ii / Centro Comercial Líneas: N4, 53`.
 */
internal data class BusStopTitle(val number: String?, val name: String, val lines: List<String>) {
    companion object {
        private val NUMBER = Regex("""^\s*\((\d+)\)\s*""")
        private val LINES = Regex("""\s*L[íi]neas?\s*:\s*(.*)$""", RegexOption.IGNORE_CASE)

        fun parse(title: String): BusStopTitle {
            var rest = title
            val number = NUMBER.find(rest)?.let {
                rest = rest.substring(it.range.last + 1)
                it.groupValues[1]
            }
            var lines = emptyList<String>()
            LINES.find(rest)?.let { match ->
                lines = match.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                rest = rest.substring(0, match.range.first)
            }
            return BusStopTitle(number, rest.trim(), lines)
        }
    }
}
