package es.zazamoving.ui.common

import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import es.zazamoving.BuildConfig
import es.zazamoving.R
import es.zazamoving.data.AppPreferences
import es.zazamoving.databinding.ItemWhatsNewBinding
import es.zazamoving.databinding.SheetWhatsNewBinding
import com.google.android.material.R as MR

/**
 * Las novedades de la versión, una sola vez tras actualizar (no al instalar
 * por primera vez). Al cerrarla no vuelve a salir hasta la siguiente versión.
 * El texto es el de la release: fastlane/…/changelogs/<versionCode>.txt.
 */
object WhatsNew {

    suspend fun showIfUpdated(activity: AppCompatActivity, preferences: AppPreferences) {
        val current = BuildConfig.VERSION_CODE
        val seen = preferences.whatsNewSeen()
        if (seen >= current) return
        preferences.setWhatsNewSeen(current)
        val items = BuildConfig.WHATS_NEW.lines().map { it.trim().removePrefix("•").trim() }.filter { it.isNotEmpty() }
        // Recién instalada (no actualizada): nada que contar.
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        if (seen == 0 && info.firstInstallTime == info.lastUpdateTime) return
        if (items.isEmpty() || activity.isFinishing) return
        show(activity, items)
    }

    private fun show(activity: AppCompatActivity, items: List<String>) {
        val sheet = BottomSheetDialog(activity)
        val content = SheetWhatsNewBinding.inflate(LayoutInflater.from(activity))
        content.version.text = activity.getString(R.string.whats_new_version, BuildConfig.VERSION_NAME.substringBefore('-'))
        items.forEachIndexed { index, text ->
            val row = ItemWhatsNewBinding.inflate(LayoutInflater.from(activity), content.items, true)
            row.text.text = text
            row.root.background = row.root.groupedBackground(
                first = index == 0, last = index == items.lastIndex, outer = 20f, inner = 4f, MR.attr.colorSurfaceContainerHigh,
            )
            (row.root.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.topMargin = if (index == 0) 0 else activity.dp(2f)
        }
        content.close.setOnClickListener { sheet.dismiss() }
        sheet.setContentView(content.root)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
    }
}
