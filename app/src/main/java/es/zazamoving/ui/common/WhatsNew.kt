package es.zazamoving.ui.common

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import es.zazamoving.BuildConfig
import es.zazamoving.R
import es.zazamoving.data.AppPreferences
import es.zazamoving.databinding.ItemWhatsNewBinding
import es.zazamoving.databinding.SheetWhatsNewBinding
import kotlinx.coroutines.delay

/**
 * Novedades: una vez tras actualizar (no al instalar), con el changelog de fastlane.
 * Las de versiones anteriores salen al pedirlas; también se abre desde Ajustes.
 */
object WhatsNew {

    /** Un respiro tras abrir la app, para que la hoja no salte de golpe. */
    private const val SHOW_DELAY_MS = 900L

    /** `true` si se enseñó la hoja. */
    suspend fun showIfUpdated(activity: AppCompatActivity, preferences: AppPreferences): Boolean {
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
    private fun history(): List<Pair<String, List<String>>> =
        BuildConfig.WHATS_NEW_HISTORY.split("\n\n").mapNotNull { block ->
            val lines = block.lines()
            val name = lines.firstOrNull()?.trim().orEmpty()
            val entries = items(lines.drop(1).joinToString("\n"))
            if (name.isEmpty() || entries.isEmpty()) null else name to entries
        }

    fun show(activity: AppCompatActivity) {
        val sheet = BottomSheetDialog(activity)
        val inflater = LayoutInflater.from(activity)
        val content = SheetWhatsNewBinding.inflate(inflater)
        content.version.text = activity.getString(R.string.whats_new_version, BuildConfig.VERSION_NAME.substringBefore('-'))
        items(BuildConfig.WHATS_NEW).forEach { addItem(inflater, content.items, it) }

        val past = history()
        content.showHistory.isVisible = past.isNotEmpty()
        content.showHistory.setOnClickListener {
            val open = !content.historyScroll.isVisible
            if (open && content.history.childCount == 0) fillHistory(activity, inflater, content.history, past)
            content.historyScroll.isVisible = open
            content.showHistory.setIconResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more)
            // Lo de antes cabe en algo menos de media pantalla; el resto se desplaza.
            if (open) content.historyScroll.capHeight(0.45)
            sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
        content.close.setOnClickListener { sheet.dismiss() }
        sheet.setContentView(content.root)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    private fun addItem(inflater: LayoutInflater, parent: ViewGroup, text: String) {
        ItemWhatsNewBinding.inflate(inflater, parent, true).text.text = text
    }

    /** Cada versión anterior: su nombre en el color principal y sus novedades en una tarjeta. */
    private fun fillHistory(activity: AppCompatActivity, inflater: LayoutInflater, parent: LinearLayout, past: List<Pair<String, List<String>>>) {
        past.forEach { (name, entries) ->
            val header = TextView(activity).apply {
                text = activity.getString(R.string.whats_new_version, name)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
                setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
                setPadding(activity.dp(4f), activity.dp(12f), 0, activity.dp(6f))
            }
            parent.addView(header)
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_tile)
                setPadding(0, activity.dp(6f), 0, activity.dp(6f))
            }
            entries.forEach { addItem(inflater, card, it) }
            parent.addView(card)
        }
    }
}
