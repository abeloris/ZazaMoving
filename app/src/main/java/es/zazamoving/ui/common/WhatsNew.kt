package es.zazamoving.ui.common

import androidx.activity.ComponentActivity
import es.zazamoving.BuildConfig
import es.zazamoving.data.AppPreferences
import es.zazamoving.feature.settings.PastVersion
import es.zazamoving.feature.settings.WhatsNewSheet
import kotlinx.coroutines.delay

/**
 * Novedades: una vez tras actualizar (no al instalar), con el changelog de fastlane.
 * Las de versiones anteriores salen al pedirlas; también se abre desde Ajustes.
 */
object WhatsNew {

    /** Un respiro tras abrir la app, para que la hoja no salte de golpe. */
    private const val SHOW_DELAY_MS = 900L

    /** `true` si se enseñó la hoja. */
    suspend fun showIfUpdated(activity: ComponentActivity, preferences: AppPreferences): Boolean {
        val current = BuildConfig.VERSION_CODE
        val seen = preferences.whatsNewSeen()
        if (seen >= current) return false
        preferences.setWhatsNewSeen(current)
        // Recién instalada (no actualizada): nada que contar.
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        if (seen == 0 && info.firstInstallTime == info.lastUpdateTime) return false
        if (items(BuildConfig.WHATS_NEW).isEmpty()) return false
        delay(SHOW_DELAY_MS)
        if (activity.isFinishing || activity.isDestroyed) return false
        show(activity)
        return true
    }

    /** Líneas de un changelog, sin viñetas ni líneas vacías. */
    private fun items(text: String): List<String> =
        text.lines().map { it.trim().removePrefix("•").trim() }.filter { it.isNotEmpty() }

    /** Versiones anteriores: nombre y novedades, de la más nueva a la más vieja. */
    private fun history(): List<PastVersion> =
        BuildConfig.WHATS_NEW_HISTORY.split("\n\n").mapNotNull { block ->
            val lines = block.lines()
            val name = lines.firstOrNull()?.trim().orEmpty()
            val entries = items(lines.drop(1).joinToString("\n"))
            if (name.isEmpty() || entries.isEmpty()) null else PastVersion(name, entries)
        }

    fun show(activity: ComponentActivity) {
        val version = BuildConfig.VERSION_NAME.substringBefore('-')
        val items = items(BuildConfig.WHATS_NEW)
        val past = history()
        activity.showComposeSheet { dismiss -> WhatsNewSheet(version, items, past, onClose = dismiss) }
    }
}
