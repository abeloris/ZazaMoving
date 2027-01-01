package es.zazamoving

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import es.zazamoving.core.settings.ThemeColor

/**
 * El icono de la app: un activity-alias por color y sólo el elegido activo. El de
 * "fondo de pantalla" usa un color dinámico del sistema (Android 12+).
 *
 * Llamar sólo con la app en segundo plano: desactivar el alias con el que se
 * abrió cierra su tarea (ver ZazaMovingApplication.IconWhenHidden).
 */
object LauncherIcon {
    private fun aliasOf(color: ThemeColor): String = when (color) {
        ThemeColor.WALLPAPER -> "LauncherWallpaper"
        ThemeColor.RED -> "LauncherRed"
        ThemeColor.GREEN -> "LauncherGreen"
        ThemeColor.BLUE -> "LauncherBlue"
        ThemeColor.PURPLE -> "LauncherPurple"
        ThemeColor.ORANGE -> "LauncherOrange"
        ThemeColor.TEAL -> "LauncherTeal"
        ThemeColor.PINK -> "LauncherPink"
    }

    /** El que el manifiesto deja activo (el del color por defecto). */
    private val DEFAULT_ALIAS = aliasOf(ThemeColor.fromName(null))

    private val all = ThemeColor.entries.map { aliasOf(it) }.distinct()

    /** Deja activo sólo el icono de [color]. No hace nada si ya lo está. */
    fun apply(context: Context, color: ThemeColor) {
        val pm = context.packageManager
        val target = aliasOf(color)
        fun component(alias: String) = ComponentName(context.packageName, "es.zazamoving.$alias")
        val state = pm.getComponentEnabledSetting(component(target))
        val targetOn = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && target == DEFAULT_ALIAS)
        val othersOff = all.filter { it != target }.all { alias ->
            val s = pm.getComponentEnabledSetting(component(alias))
            s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || (s == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && alias != DEFAULT_ALIAS)
        }
        if (targetOn && othersOff) return
        // Primero se activa el nuevo: así nunca se queda la app sin icono.
        pm.setComponentEnabledSetting(component(target), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it != target }.forEach { alias ->
            pm.setComponentEnabledSetting(component(alias), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
