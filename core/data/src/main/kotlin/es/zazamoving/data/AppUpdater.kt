package es.zazamoving.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.common.AppInfo
import es.zazamoving.core.update.AppRelease
import es.zazamoving.core.update.AppReleases
import es.zazamoving.data.network.getText
import es.zazamoving.data.network.logIfUnreadable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** En qué va la actualización. */
sealed interface UpdateState {
    data object Idle : UpdateState

    data class Downloading(val percent: Int) : UpdateState

    /** Android tiene que preguntar a quien usa la app: lo lanza MainActivity en cuanto esté a la vista. */
    data class Confirm(val intent: Intent) : UpdateState

    /** Esperando a que Android termine (con su propia ventana). */
    data object Installing : UpdateState

    data class Failed(val reason: Reason) : UpdateState

    enum class Reason { DOWNLOAD, NOT_OURS, INSTALL }
}

/**
 * Actualizaciones desde las releases de GitHub de [repo] (lo pone release.yml;
 * vacío, no hay actualizador). Descarga el APK, comprueba que es esta app,
 * más nueva y con la misma firma, y lo instala con el instalador de Android.
 */
class AppUpdater(
    private val context: Context,
    private val http: OkHttpClient,
    private val preferences: AppPreferences,
    private val info: AppInfo,
) {
    private val repo: String = info.updatesRepo

    val enabled: Boolean = AppReleases.isValidRepo(repo)

    // El APK pesa ~25 MB: sin la caché HTTP y sin el límite total de 30 s.
    private val downloadClient = http.newBuilder().cache(null).callTimeout(0, TimeUnit.SECONDS).build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private val _available = MutableStateFlow<AppRelease?>(null)

    /** La versión nueva encontrada en la última comprobación de esta sesión. */
    val available: StateFlow<AppRelease?> = _available.asStateFlow()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Pregunta a GitHub. `Success(null)`: ya está al día. */
    suspend fun check(): Outcome<AppRelease?> {
        if (!enabled) return Outcome.Success(null)
        val url = AppReleases.latestUrl(repo)
        val result = when (val text = http.getText(url, accept = "application/vnd.github+json")) {
            is Outcome.Success -> AppReleases.parse(text.value).logIfUnreadable(url)
            is Outcome.Failure -> text
        }
        return when {
            result is Outcome.Success -> {
                preferences.setUpdateCheckedAt(System.currentTimeMillis())
                val newer = result.value?.takeIf { AppReleases.isNewer(it.version, info.versionName) }
                _available.value = newer
                Outcome.Success(newer)
            }
            // Sin ninguna release publicada, GitHub da 404.
            (result as Outcome.Failure).error == DataError.ServerRefused(404) -> Outcome.Success(null)
            else -> result
        }
    }

    /** Al abrir la app: una vez al día si está activado, y sin volver a ofrecer la que se dejó para luego. */
    suspend fun checkIfDue(): AppRelease? {
        if (!enabled || !preferences.autoUpdates.first()) return null
        val since = System.currentTimeMillis() - preferences.updateCheckedAt()
        if (since in 0 until CHECK_EVERY_MILLIS) return null
        val release = (check() as? Outcome.Success)?.value ?: return null
        return release.takeIf { it.version != preferences.updateDismissed() }
    }

    suspend fun dismiss(release: AppRelease) = preferences.setUpdateDismissed(release.version)

    /** Descarga e instala; sigue aunque se cierre la hoja. */
    fun install(release: AppRelease) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Downloading(0)
            val apk = withContext(Dispatchers.IO) { download(release) }
            if (apk == null) {
                _state.value = UpdateState.Failed(UpdateState.Reason.DOWNLOAD)
                return@launch
            }
            if (!withContext(Dispatchers.IO) { isNewerVersionOfThisApp(apk) }) {
                apk.delete()
                _state.value = UpdateState.Failed(UpdateState.Reason.NOT_OURS)
                return@launch
            }
            _state.value = UpdateState.Installing
            val started = withContext(Dispatchers.IO) { runCatching { commit(apk) }.isSuccess }
            if (!started) _state.value = UpdateState.Failed(UpdateState.Reason.INSTALL)
        }
    }

    /** Lo que dice Android de la instalación (desde [UpdateInstallReceiver]). */
    fun onInstallStatus(status: Int, confirm: Intent?) {
        _state.value = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                confirm?.let { UpdateState.Confirm(it) } ?: UpdateState.Failed(UpdateState.Reason.INSTALL)
            // Al terminar bien Android cierra la app; cancelar no es un error.
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Idle
            else -> UpdateState.Failed(UpdateState.Reason.INSTALL)
        }
    }

    /** MainActivity ya abrió la ventana de Android. */
    fun confirmShown() {
        if (_state.value is UpdateState.Confirm) _state.value = UpdateState.Installing
    }

    fun clearFailure() {
        if (_state.value is UpdateState.Failed) _state.value = UpdateState.Idle
    }

    private suspend fun download(release: AppRelease): File? {
        val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "ZazaMoving.apk")
        val request = Request.Builder().url(release.apkUrl).get().build()
        return try {
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkBytes
                var read = 0L
                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            read += n
                            if (total > 0) _state.value = UpdateState.Downloading((read * 100 / total).toInt().coerceIn(0, 100))
                            currentCoroutineContext().ensureActive()
                        }
                    }
                }
                file.takeIf { release.apkBytes <= 0 || read == release.apkBytes }
            }
        } catch (_: IOException) {
            null
        }
    }

    /** Mismo paquete, versionCode mayor y misma firma: si no, ni se intenta. */
    private fun isNewerVersionOfThisApp(apk: File): Boolean {
        val pm = context.packageManager
        val archive = packageInfo { pm.getPackageArchiveInfo(apk.path, it) } ?: return false
        val installed = packageInfo { pm.getPackageInfo(context.packageName, it) } ?: return false
        return archive.packageName == context.packageName &&
            PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed) &&
            signers(archive).let { it.isNotEmpty() && it == signers(installed) }
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(read: (Int) -> PackageInfo?): PackageInfo? = runCatching {
        read(if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures.orEmpty().map { it.toCharsString() }.toSet()
    }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Si la app ya se instaló a sí misma antes, Android 12+ no vuelve a preguntar.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("ZazaMoving.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val status = PendingIntent.getBroadcast(context, id, Intent(context, UpdateInstallReceiver::class.java), flags)
            session.commit(status.intentSender)
        }
    }

    private companion object {
        const val CHECK_EVERY_MILLIS = 20L * 60 * 60 * 1000
    }
}
