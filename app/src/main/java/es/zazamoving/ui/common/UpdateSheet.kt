package es.zazamoving.ui.common

import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import es.zazamoving.core.update.AppRelease
import es.zazamoving.data.AppUpdater
import kotlinx.coroutines.launch
import es.zazamoving.feature.settings.UpdateSheet as UpdateSheetContent

/** "Hay una versión nueva": sus novedades y un botón que la descarga e instala. */
object UpdateSheet {

    fun show(activity: ComponentActivity, release: AppRelease, updater: AppUpdater) {
        val size = release.apkBytes.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(activity, it) }
        val needsPermission = !activity.packageManager.canRequestPackageInstalls()
        activity.showComposeSheet { dismiss ->
            val state by updater.state.collectAsStateWithLifecycle()
            UpdateSheetContent(
                release = release,
                size = size,
                state = state,
                needsPermission = needsPermission,
                onLater = {
                    activity.lifecycleScope.launch { updater.dismiss(release) }
                    dismiss()
                },
                onUpdate = {
                    updater.clearFailure()
                    updater.install(release)
                },
            )
        }
    }
}
