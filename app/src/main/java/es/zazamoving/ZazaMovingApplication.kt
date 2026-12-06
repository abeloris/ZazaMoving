package es.zazamoving

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import es.zazamoving.data.MapFraming
import es.zazamoving.data.StartupSettings
import es.zazamoving.data.ThemeColor
import es.zazamoving.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.maplibre.android.MapLibre

class ZazaMovingApplication : Application() {

    lateinit var container: AppContainer
        private set

    /**
     * Tema, color y último encuadre del mapa, leídos una sola vez al arrancar.
     * Se necesitan antes de dibujar nada (si no, la app parpadea con el tema
     * equivocado y el mapa salta desde el Pilar). Son unos pocos bytes.
     */
    lateinit var startup: StartupSettings

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        container = AppContainer(this)
        startup = runBlocking { container.preferences.startup() }
        applyTheme(startup.mode)
        registerActivityLifecycleCallbacks(IconWhenHidden())
    }

    fun rememberThemeColor(color: ThemeColor) {
        startup = startup.copy(color = color)
    }

    /**
     * El icono de la app se cambia cuando no se ve ninguna pantalla suya. Al
     * desactivar el icono con el que se abrió, Android cierra esa tarea: con la
     * app delante, se cerraba de golpe al elegir un color. En segundo plano no
     * se nota. También corrige el icono si no cuadra con el color guardado
     * (p. ej. si se cerró la app antes de cambiarlo).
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

fun applyTheme(mode: ThemeMode) {
    AppCompatDelegate.setDefaultNightMode(
        when (mode) {
            ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
        },
    )
}

/**
 * Superpone al tema de [this] el color elegido en ajustes, antes de inflar
 * nada. "Fondo de pantalla" usa los colores dinámicos del sistema; sin ellos
 * (Android < 12), el rojo.
 */
fun Activity.applyChosenColor() {
    val color = (application as ZazaMovingApplication).startup.color
    if (color == ThemeColor.WALLPAPER && DynamicColors.isDynamicColorAvailable()) {
        DynamicColors.applyToActivityIfAvailable(this)
    } else {
        theme.applyStyle(color.overlay ?: ThemeColor.RED.overlay!!, true)
    }
}
