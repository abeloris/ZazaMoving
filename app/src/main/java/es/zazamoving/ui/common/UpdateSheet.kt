package es.zazamoving.ui.common

import android.text.format.Formatter
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import es.zazamoving.R
import es.zazamoving.core.update.AppRelease
import es.zazamoving.data.AppUpdater
import es.zazamoving.data.UpdateState
import es.zazamoving.databinding.ItemWhatsNewBinding
import es.zazamoving.databinding.SheetUpdateBinding
import kotlinx.coroutines.launch

/** "Hay una versión nueva": sus novedades y un botón que la descarga e instala. */
object UpdateSheet {

    fun show(activity: AppCompatActivity, release: AppRelease, updater: AppUpdater) {
        val sheet = BottomSheetDialog(activity)
        val inflater = LayoutInflater.from(activity)
        val content = SheetUpdateBinding.inflate(inflater)
        val size = Formatter.formatShortFileSize(activity, release.apkBytes)
        content.version.text = if (release.apkBytes > 0) activity.getString(R.string.update_version, release.version, size) else release.version
        release.notes.ifEmpty { listOf(activity.getString(R.string.update_no_notes)) }.forEach {
            ItemWhatsNewBinding.inflate(inflater, content.items, true).text.text = it
        }
        content.hint.isVisible = !activity.packageManager.canRequestPackageInstalls()

        content.later.setOnClickListener {
            activity.lifecycleScope.launch { updater.dismiss(release) }
            sheet.dismiss()
        }
        content.update.setOnClickListener {
            updater.clearFailure()
            updater.install(release)
        }

        // La descarga sigue aunque se cierre la hoja; aquí sólo se enseña cómo va.
        val watching = activity.lifecycleScope.launch {
            updater.state.collect { state ->
                val busy = state is UpdateState.Downloading || state is UpdateState.Confirm || state is UpdateState.Installing
                content.update.isEnabled = !busy
                content.progress.isVisible = busy
                content.error.isVisible = state is UpdateState.Failed
                when (state) {
                    is UpdateState.Downloading -> {
                        content.progress.isIndeterminate = false
                        content.progress.setProgressCompat(state.percent, true)
                        content.update.text = activity.getString(R.string.update_downloading, state.percent)
                    }
                    is UpdateState.Confirm, UpdateState.Installing -> {
                        content.progress.isIndeterminate = true
                        content.update.text = activity.getString(R.string.update_installing)
                    }
                    is UpdateState.Failed -> {
                        content.error.setText(
                            when (state.reason) {
                                UpdateState.Reason.DOWNLOAD -> R.string.update_failed_download
                                UpdateState.Reason.NOT_OURS -> R.string.update_failed_not_ours
                                UpdateState.Reason.INSTALL -> R.string.update_failed_install
                            },
                        )
                        content.update.setText(R.string.update_retry)
                    }
                    UpdateState.Idle -> content.update.setText(R.string.update_now)
                }
            }
        }
        sheet.setOnDismissListener { watching.cancel() }
        sheet.setContentView(content.root)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }
}
