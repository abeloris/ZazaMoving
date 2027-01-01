package es.zazamoving.core.settings

/** Tema de la app. [SYSTEM] sigue el ajuste del teléfono. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Color de acento elegible. [seed] es la muestra que se pinta en ajustes y el color
 * del que salen las paletas Material 3 (core/designsystem, de tools/palettes.py).
 */
enum class ThemeColor(val seed: Long) {
    /** Material You: los colores del fondo de pantalla (Android 12+). */
    WALLPAPER(0),
    RED(0xFFC8102E),
    GREEN(0xFF0F6E56),
    BLUE(0xFF1565C0),
    PURPLE(0xFF6A1B9A),
    ORANGE(0xFFE65100),
    TEAL(0xFF00838F),
    PINK(0xFFAD1457),
    ;

    companion object {
        /** Fondo de pantalla por defecto (el rojo, antes por defecto, no gustaba), y para cualquier valor desconocido. */
        fun fromName(name: String?): ThemeColor = entries.firstOrNull { it.name == name } ?: WALLPAPER
    }
}
