package es.zazamoving.ui.map

import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.constants.MapLibreConstants
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.gestures.ShoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap

/**
 * Gestos como en Google Maps: el zoom no arrastra un giro (umbral de giro de MapLibre,
 * que sube al pellizcar), el zoom se para al soltar e inclinar pide un arrastre vertical
 * claro, hasta [MAX_TILT]. Cuenta los dedos en el mapa ([touching]): mientras tanto la
 * cámara no se mueve sola (seguir la posición, la brújula).
 */
internal class MapGestures(
    private val map: MapLibreMap,
    density: Float,
    private val onTilt: () -> Unit,
    private val onTiltEnd: () -> Unit,
    private val onRotateStart: () -> Unit,
) {
    var touching = 0

    /** MapLibre recorta a 60° en Java; el motor admite más (ver PitchUnlock). */
    private var pitchUnlock: PitchUnlock? = PitchUnlock.of(map)

    init {
        pitchUnlock?.let { runCatching { it.setMax(MAX_TILT) }.onFailure { pitchUnlock = null } }
        if (pitchUnlock == null) map.setMaxPitchPreference(MapLibreConstants.MAXIMUM_TILT)
        map.uiSettings.isScaleVelocityAnimationEnabled = false
        map.gesturesManager.shoveGestureDetector.apply {
            pixelDeltaThreshold = TILT_THRESHOLD_DP * density
            maxShoveAngle = TILT_MAX_ANGLE_DEGREES
        }
        // El gesto de inclinar de MapLibre recorta a 60° en cada paso: por encima, devolvía el
        // mapa a 60° y la app lo subía otra vez, y temblaba. Se sustituye entero.
        map.gesturesManager.setShoveGestureListener(object : ShoveGestureDetector.SimpleOnShoveGestureListener() {
            private var startTilt = 0.0

            override fun onShoveBegin(detector: ShoveGestureDetector): Boolean {
                if (!map.uiSettings.isTiltGesturesEnabled) return false
                map.cancelTransitions()
                startTilt = map.cameraPosition.tilt
                map.gesturesManager.moveGestureDetector.isEnabled = false
                touching++
                return true
            }

            override fun onShove(detector: ShoveGestureDetector, deltaPixelsSinceLast: Float, deltaPixelsSinceStart: Float): Boolean {
                val max = if (pitchUnlock != null) MAX_TILT else MapLibreConstants.MAXIMUM_TILT
                val tilt = (startTilt - SHOVE_DEGREES_PER_PIXEL * deltaPixelsSinceStart).coerceIn(0.0, max)
                val unlock = pitchUnlock
                if (unlock == null || runCatching { unlock.setPitch(tilt) }.isFailure) {
                    pitchUnlock = null
                    map.moveCamera(CameraUpdateFactory.tiltTo(tilt.coerceAtMost(MapLibreConstants.MAXIMUM_TILT)))
                }
                onTilt()
                return true
            }

            override fun onShoveEnd(detector: ShoveGestureDetector, velocityX: Float, velocityY: Float) {
                map.gesturesManager.moveGestureDetector.isEnabled = true
                release()
                onTiltEnd()
            }
        })
        map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) {
                touching++
            }

            override fun onMove(detector: MoveGestureDetector) = Unit

            override fun onMoveEnd(detector: MoveGestureDetector) = release()
        })
        map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) {
                touching++
            }

            override fun onScale(detector: StandardScaleGestureDetector) = Unit

            override fun onScaleEnd(detector: StandardScaleGestureDetector) = release()
        })
        // Girar con dos dedos funciona siempre y sale del modo brújula.
        map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
            override fun onRotateBegin(detector: RotateGestureDetector) {
                touching++
                onRotateStart()
            }

            override fun onRotate(detector: RotateGestureDetector) = Unit

            override fun onRotateEnd(detector: RotateGestureDetector) = release()
        })
    }

    private fun release() {
        touching = (touching - 1).coerceAtLeast(0)
    }

    private companion object {
        /**
         * Inclinación máxima a mano (grados). CoMaps llega a 55°, pero con un campo de visión
         * de 60° (MapLibre: 37°, y no deja cambiarlo): lo alto de la pantalla mira a 85° de la
         * vertical. Con 70° aquí se mira a 88°: se ve igual de lejos sin llegar al horizonte
         * (más allá, el motor carga teselas hasta 100 veces más lejos).
         */
        const val MAX_TILT = 70.0
        const val SHOVE_DEGREES_PER_PIXEL = 0.1

        /** Inclinar: 28 dp en vertical (±15°). */
        const val TILT_THRESHOLD_DP = 28f
        const val TILT_MAX_ANGLE_DEGREES = 15f
    }
}
