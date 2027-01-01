package es.zazamoving.ui.map

import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.exp
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/**
 * Gira (y, si se sigue, mueve) la cámara con la brújula en cada fotograma, acercándose a la
 * orientación del móvil con un suavizado por tiempo. Animaciones de cámara encadenadas cada
 * pocos cientos de milisegundos iban a tirones: cada una arranca despacio y frena.
 */
class HeadingCamera(private val map: MapLibreMap, private val canMove: () -> Boolean) : Choreographer.FrameCallback {

    private var bearing: Double? = null
    private var position: LatLng? = null
    private var zoom: Double? = null
    private var tilt: Double? = null
    private var lastFrameNanos = 0L
    private var running = false

    /** Nueva orientación del móvil y, si se sigue, la posición (y zoom o inclinación); la cámara llega sola. */
    fun update(bearing: Float, position: LatLng?, zoom: Double? = null, tilt: Double? = null) {
        this.bearing = bearing.toDouble()
        this.position = position
        zoom?.let { this.zoom = it }
        tilt?.let { this.tilt = it }
        if (!running) {
            running = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun stop() {
        running = false
        bearing = null
        position = null
        zoom = null
        tilt = null
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val wanted = bearing ?: return stop()
        val dt = if (lastFrameNanos == 0L) FRAME_S else ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.1)
        lastFrameNanos = frameTimeNanos
        if (!canMove()) {
            // Con los dedos en el mapa no se mueve; se sigue mirando para retomar al soltar.
            Choreographer.getInstance().postFrameCallback(this)
            return
        }
        val camera = map.cameraPosition
        // Lo que falta se recorre en proporción al tiempo: igual de suave a 60 que a 120 Hz.
        val k = 1 - exp(-dt / TIME_CONSTANT_S)
        val turn = shortest(camera.bearing, wanted)
        val builder = CameraPosition.Builder(camera)
        var done = abs(turn) < 0.1
        if (!done) builder.bearing(camera.bearing + turn * k)
        position?.let { target ->
            val from = camera.target ?: target
            val dLat = target.latitude - from.latitude
            val dLon = target.longitude - from.longitude
            if (abs(dLat) > 1e-7 || abs(dLon) > 1e-7) {
                builder.target(LatLng(from.latitude + dLat * k, from.longitude + dLon * k))
                done = false
            }
        }
        zoom?.let { target ->
            if (abs(target - camera.zoom) < 0.01) zoom = null else builder.zoom(camera.zoom + (target - camera.zoom) * k).also { done = false }
        }
        tilt?.let { target ->
            if (abs(target - camera.tilt) < 0.1) tilt = null else builder.tilt(camera.tilt + (target - camera.tilt) * k).also { done = false }
        }
        if (done) {
            running = false
            return
        }
        map.moveCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
        Choreographer.getInstance().postFrameCallback(this)
    }

    private companion object {
        const val FRAME_S = 1 / 60.0

        /** Cuánto tarda en recorrer ~63 % de lo que falta: rápido para ir a la par, sin temblar. */
        const val TIME_CONSTANT_S = 0.09

        fun shortest(from: Double, to: Double): Double = ((to - from + 540.0) % 360.0) - 180.0
    }
}
