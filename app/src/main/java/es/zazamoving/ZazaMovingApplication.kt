package es.zazamoving

import android.app.Activity
import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import dagger.hilt.android.HiltAndroidApp
import es.zazamoving.core.settings.ThemeColor
import es.zazamoving.core.settings.ThemeMode
import es.zazamoving.data.MapFraming
import es.zazamoving.data.StartupSettings
import kotlinx.coroutines.runBlocking
import org.maplibre.android.MapLibre

@HiltAndroidApp
class ZazaMovingApplication : Application() {

    /**
     * Tema, color y último encuadre del mapa, leídos una sola vez al arrancar.
     * Se necesitan antes de dibujar nada (si no, la app parpadea con el tema
     * equivocado y el mapa salta desde el Pilar). Son unos pocos bytes.
     */
    lateinit var startup: StartupSettings

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        startup = runBlocking { appContainer.preferences.startup() }
        applyTheme(this, startup.mode)
        registerActivityLifecycleCallbacks(IconWhenHidden())
    }

    fun rememberThemeColor(color: ThemeColor) {
        startup = startup.copy(color = color)
    }

    fun rememberPureBlack(value: Boolean) {
        startup = startup.copy(pureBlack = value)
    }

    fun rememberThemeMode(mode: ThemeMode) {
        startup = startup.copy(mode = mode)
    }

    /**
     * Cambia el icono sólo sin ninguna pantalla a la vista: desactivar el alias con
     * el que se abrió cierra la tarea. También lo corrige si no cuadra con el guardado.
     */
    private inner class IconWhenHidden : ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            started++
        }

        override fun onActivityStopped(activity: Activity) {
            started--
            // Una actividad que se recrea (cambio de tema) se para y vuelve enseguida: no cuenta.
            if (started > 0 || activity.isChangingConfigurations) return
            val color = startup.color
            Thread { LauncherIcon.apply(this@ZazaMovingApplication, color) }.start()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Para que una actividad recreada (cambio de tema) vuelva al mismo encuadre. */
    fun rememberFraming(framing: MapFraming) {
        startup = startup.copy(framing = framing)
    }
}

/**
 * Modo claro u oscuro de ajustes. En Android 12+ lo guarda y lo aplica el sistema a toda la
 * app; antes, cada actividad lo pone en su configuración ([nightUiMode]).
 */
fun applyTheme(context: Context, mode: ThemeMode) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val night = when (mode) {
        ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
        ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
    }
    context.getSystemService(UiModeManager::class.java).setApplicationNightMode(night)
}

/** [uiMode] con el modo noche de [mode] (para Android < 12). */
fun nightUiMode(uiMode: Int, mode: ThemeMode): Int {
    val night = when (mode) {
        ThemeMode.SYSTEM -> return uiMode
        ThemeMode.LIGHT -> Configuration.UI_MODE_NIGHT_NO
        ThemeMode.DARK -> Configuration.UI_MODE_NIGHT_YES
    }
    return (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
}
