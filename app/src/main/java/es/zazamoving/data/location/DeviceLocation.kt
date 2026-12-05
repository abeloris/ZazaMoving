package es.zazamoving.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import es.zazamoving.core.geo.Coordinates
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Posición del LocationManager de Android (proveedores GPS y red). */
class DeviceLocation(private val context: Context) {

    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Emite la última posición conocida y luego las actualizaciones, mientras se observe. */
    @SuppressLint("MissingPermission")
    fun updates(): Flow<Coordinates> = callbackFlow {
        if (!hasPermission()) {
            close()
            return@callbackFlow
        }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }

        providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { trySend(it.toCoordinates()) }

        // Filtro contra saltos: con GPS reciente, la posición por red (de cientos
        // de metros de error) no cuenta; y una lectura muy imprecisa no pisa a
        // una buena de hace poco. Navegando, un salto así cambiaría de tramo.
        var lastGpsMillis = 0L
        var lastSent: Location? = null
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val now = System.currentTimeMillis()
                val isGps = location.provider == LocationManager.GPS_PROVIDER
                if (isGps) lastGpsMillis = now
                if (!isGps && now - lastGpsMillis < GPS_PREFERRED_MILLIS) return
                val previous = lastSent
                val poor = location.hasAccuracy() && location.accuracy > POOR_ACCURACY_METERS
                if (poor && previous != null && previous.hasAccuracy() && previous.accuracy < location.accuracy &&
                    now - previous.time < KEEP_GOOD_FIX_MILLIS
                ) {
                    return
                }
                lastSent = location
                trySend(location.toCoordinates())
            }

            @Deprecated("Requerido en API < 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) = Unit
        }
        providers.forEach { provider ->
            runCatching {
                manager.requestLocationUpdates(provider, UPDATE_MILLIS, UPDATE_METERS, listener, Looper.getMainLooper())
            }
        }
        awaitClose { manager.removeUpdates(listener) }
    }.distinctUntilChanged()

    private fun Location.toCoordinates() = Coordinates(latitude, longitude)

    private companion object {
        const val UPDATE_MILLIS = 3_000L
        const val UPDATE_METERS = 5f
        const val GPS_PREFERRED_MILLIS = 20_000L
        const val POOR_ACCURACY_METERS = 100f
        const val KEEP_GOOD_FIX_MILLIS = 30_000L
    }
}
