package es.zazamoving.data.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import es.zazamoving.core.geo.Coordinates
import kotlin.math.abs
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Hacia dónde apunta la parte de arriba del móvil, en grados desde el norte
 * geográfico (0–360), con el sensor de rotación (brújula + giroscopio).
 */
class DeviceHeading(private val context: Context) {

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotation: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)

    val available: Boolean get() = rotation != null

    /**
     * Emite la orientación suavizada mientras se observe, sólo cuando cambia
     * más de [MIN_CHANGE_DEGREES] (para no redibujar el mapa sin parar).
     * [near] corrige la declinación magnética (en Zaragoza, ~1°).
     */
    fun updates(near: () -> Coordinates?): Flow<Float> {
        val sensor = rotation ?: return emptyFlow()
        return callbackFlow {
            val matrix = FloatArray(9)
            val remapped = FloatArray(9)
            val angles = FloatArray(3)
            var smoothed: Float? = null
            var sent: Float? = null
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    // Con la pantalla girada, "arriba" es otro eje del móvil.
                    val (x, y) = when (displayRotation()) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    SensorManager.remapCoordinateSystem(matrix, x, y, remapped)
                    SensorManager.getOrientation(remapped, angles)
                    var degrees = Math.toDegrees(angles[0].toDouble()).toFloat()
                    near()?.let { degrees += declination(it) }
                    val current = smoothed
                    // Filtro paso bajo por el camino corto (de 359° a 1° son 2°, no 358°).
                    val next = if (current == null) degrees else current + SMOOTHING * shortest(current, degrees)
                    val value = normalise(next)
                    smoothed = value
                    val last = sent
                    if (last == null || abs(shortest(last, value)) >= MIN_CHANGE_DEGREES) {
                        sent = value
                        trySend(value)
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            // A ritmo de juego (~50 Hz): la cámara se mueve en cada fotograma y necesita datos frescos.
            sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            awaitClose { sensors.unregisterListener(listener) }
        }
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int =
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

    private var declinationCache: Pair<Coordinates, Float>? = null

    private fun declination(at: Coordinates): Float {
        declinationCache?.let { (where, value) -> if (where.distanceTo(at) < 10_000) return value }
        val value = GeomagneticField(at.latitude.toFloat(), at.longitude.toFloat(), 0f, System.currentTimeMillis()).declination
        declinationCache = at to value
        return value
    }

    private companion object {
        /** Poco suavizado aquí (el sensor de rotación ya mezcla el giroscopio): más, y el mapa va con retraso. */
        const val SMOOTHING = 0.5f
        const val MIN_CHANGE_DEGREES = 0.3f

        fun normalise(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

        /** Diferencia con signo de [from] a [to] por el camino corto (−180..180). */
        fun shortest(from: Float, to: Float): Float = ((to - from + 540f) % 360f) - 180f
    }
}
