package es.zazamoving.core.common

/**
 * Lo que la app sabe de sí misma al compilar (BuildConfig de :app), para los
 * módulos que no lo ven: versión, contacto para Transitous y repo de GitHub.
 */
data class AppInfo(
    val versionName: String,
    val versionCode: Int,
    /** URL pública del proyecto para el User-Agent (vacío en la repo). */
    val contact: String,
    /** "owner/repo" de GitHub para las actualizaciones; vacío, sin actualizador. */
    val updatesRepo: String,
    /** Novedades de esta versión y de las anteriores (fastlane/…/changelogs). */
    val whatsNew: String,
    val whatsNewHistory: String,
) {
    val userAgent: String
        get() = buildString {
            append("ZazaMoving/$versionName (Android")
            if (contact.isNotBlank()) append("; $contact")
            append(")")
        }
}
