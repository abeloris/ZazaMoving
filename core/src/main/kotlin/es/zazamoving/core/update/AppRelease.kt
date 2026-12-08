package es.zazamoving.core.update

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.lenientJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Una versión publicada en GitHub, con su APK. */
data class AppRelease(
    val version: String,
    val notes: List<String>,
    val apkUrl: String,
    val apkBytes: Long,
)

object AppReleases {

    /** `owner/repo` de GitHub; cualquier otra cosa deja la app sin actualizador. */
    private val REPO = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

    private const val MAX_NOTES = 8

    fun isValidRepo(repo: String): Boolean = REPO.matches(repo)

    fun latestUrl(repo: String): String = "https://api.github.com/repos/$repo/releases/latest"

    /**
     * Lee la respuesta de `releases/latest`. `null` si no es una versión que
     * se pueda instalar: borrador, prerelease, etiqueta rara o sin APK.
     */
    fun parse(json: String): Outcome<AppRelease?> {
        val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
            ?: return Outcome.Failure(DataError.MalformedResponse("release: no es un objeto JSON"))
        fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
        if (root.flag("draft") || root.flag("prerelease")) return Outcome.Success(null)
        val version = root.text("tag_name")?.removePrefix("v")?.takeIf { parts(it) != null }
            ?: return Outcome.Success(null)
        val apk = (root["assets"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { asset ->
                asset.text("name")?.endsWith(".apk", ignoreCase = true) == true &&
                    asset.text("state").let { it == null || it == "uploaded" } &&
                    asset.text("browser_download_url")?.startsWith("https://") == true
            }
            ?: return Outcome.Success(null)
        return Outcome.Success(
            AppRelease(
                version = version,
                notes = notes(root.text("body").orEmpty()),
                apkUrl = apk.text("browser_download_url")!!,
                apkBytes = (apk["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
            ),
        )
    }

    /** Las líneas del texto de la release (el changelog de fastlane), sin viñetas. */
    fun notes(body: String): List<String> = body.lines()
        .map { it.trim().removePrefix("•").removePrefix("-").removePrefix("*").trim() }
        .filter { it.isNotEmpty() }
        .take(MAX_NOTES)

    /** Si [remote] es posterior a [installed]. Ignora el sufijo (`1.0.5-pruebas`). */
    fun isNewer(remote: String, installed: String): Boolean {
        val a = parts(remote.removePrefix("v")) ?: return false
        val b = parts(installed.removePrefix("v")) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(version: String): List<Int>? =
        version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() }
}
