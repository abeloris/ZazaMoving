package es.zazamoving.ui.map

import java.lang.reflect.Method
import org.maplibre.android.maps.MapLibreMap

/**
 * Inclinación por encima de 60°. MapLibre Android la recorta a 60° solo en
 * Java (`setMaxPitchPreference`, el gesto de dos dedos y
 * `CameraPosition.Builder.tilt`); su motor nativo admite mucho más
 * (`PITCH_MAX` = 180° en 13.4.1). Esto llama al motor directamente.
 *
 * Si MapLibre cambia por dentro y no se encuentra el acceso, [of] da null y el
 * mapa se queda en 60°, sin fallar. Las reglas de R8 están en proguard-rules.pro.
 */
internal class PitchUnlock private constructor(
    private val native: Any,
    private val setMaxPitch: Method,
    private val setPitch: Method,
) {
    fun setMax(degrees: Double) {
        setMaxPitch.invoke(native, degrees)
    }

    /** Sin animación: para seguir el dedo. */
    fun setPitch(degrees: Double) {
        setPitch.invoke(native, degrees, 0L)
    }

    companion object {
        fun of(map: MapLibreMap): PitchUnlock? = runCatching {
            val field = MapLibreMap::class.java.getDeclaredField("nativeMapView").apply { isAccessible = true }
            val type = field.type
            PitchUnlock(
                native = field.get(map) ?: return null,
                setMaxPitch = type.getDeclaredMethod("setMaxPitch", Double::class.javaPrimitiveType).apply { isAccessible = true },
                setPitch = type.getDeclaredMethod("setPitch", Double::class.javaPrimitiveType, Long::class.javaPrimitiveType)
                    .apply { isAccessible = true },
            )
        }.getOrNull()
    }
}
