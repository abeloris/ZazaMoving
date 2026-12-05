package es.zazamoving.core.search

import java.text.Normalizer

/** Minúsculas, sin tildes ni signos: "Pza. La Ermita" y "pza la ermita" se comparan igual. */
object TextNormalizer {
    private val DIACRITICS = Regex("""\p{Mn}+""")
    private val NON_ALNUM = Regex("""[^a-z0-9]+""")

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return NON_ALNUM.replace(DIACRITICS.replace(decomposed, ""), " ").trim()
    }
}
