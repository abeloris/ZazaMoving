package es.zazamoving.navigation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.IBinder
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import es.zazamoving.R
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.core.journey.LegMode
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.journey.JourneyViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Lo que enseña la notificación, y el botón "Terminar" de vuelta a la app. */
object NavigationStatus {
    /** [chronometerSince]: con la bici cogida, desde cuándo (la notificación cuenta el tiempo sola). */
    data class Shown(val text: NavText, val progressPercent: Int, val chronometerSince: Long? = null)

    private val _state = MutableStateFlow<Shown?>(null)
    val state: StateFlow<Shown?> = _state.asStateFlow()

    private val _stopRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val stopRequests: SharedFlow<Unit> = _stopRequests.asSharedFlow()

    fun update(value: Shown?) {
        _state.value = value
    }

    internal fun requestStop() {
        _stopRequests.tryEmit(Unit)
    }
}

/**
 * Servicio en primer plano mientras se navega: enseña la notificación de
 * navegación (qué toca, paradas, llegada) y mantiene viva la app para que el
 * seguimiento siga con la pantalla apagada o desde otra app. No pide
 * ubicación por su cuenta: la usa la app, que con él sigue en marcha.
 */
class NavigationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var updates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            NavigationStatus.requestStop()
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val first = NavigationStatus.state.value
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                build(first),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (e: RuntimeException) {
            // Sin permiso de ubicación o arrancado desde segundo plano: se navega igual, sin notificación.
            stopSelf()
            return START_NOT_STICKY
        }
        updates?.cancel()
        updates = scope.launch {
            NavigationStatus.state.filterNotNull().collect { shown ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build(shown))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun build(shown: NavigationStatus.Shown?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, NavigationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = shown?.text
        val detail = text?.details?.joinToString(" · ").orEmpty()
        val expanded = listOfNotNull(detail.ifEmpty { null }, text?.stopsLine).joinToString("\n")
        val mode = text?.mode ?: LegMode.WALK
        val since = shown?.chronometerSince
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_navigation)
            // El color del tema elegido en ajustes, como el resto de la app.
            .setColor((application as ZazaMovingApplication).startup.color.seed.toInt())
            .setLargeIcon(modeBadge(mode))
            .setContentTitle(text?.instruction ?: getString(R.string.nav_channel))
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setProgress(100, shown?.progressPercent ?: 0, shown == null)
            .setContentIntent(open)
            .addAction(R.drawable.ic_close, getString(R.string.nav_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            // Con la bici cogida, el cronómetro corre en la notificación (también en la pantalla de bloqueo).
            .setShowWhen(since != null)
            .setUsesChronometer(since != null)
            .setWhen(since ?: System.currentTimeMillis())
            .setSubText(text?.biziCost)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** El icono del modo en un círculo de su color, igual que en los tramos de la ruta. */
    private fun modeBadge(mode: LegMode): Bitmap {
        val size = (48 * resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(this@NavigationService, JourneyViews.color(mode)) }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val icon = AppCompatResources.getDrawable(this, JourneyViews.icon(mode))!!.mutate()
        icon.setTint(Color.WHITE)
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        return bitmap
    }

    companion object {
        private const val CHANNEL_ID = "navigation"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_STOP = "es.zazamoving.navigation.STOP"
        private const val ALERTS_CHANNEL_ID = "trip_alerts"
        private const val ALERT_NOTIFICATION_ID = 43

        /**
         * Un aviso que sí suena y vibra (la notificación de navegación es
         * silenciosa): el cronómetro de la Bizi o "bajas en la próxima".
         */
        fun alert(context: Context, content: Pair<String, String>) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(ALERTS_CHANNEL_ID, context.getString(R.string.trip_alerts_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.trip_alerts_channel_detail)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val open = PendingIntent.getActivity(
                context, 2,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_navigation)
                .setColor((context.applicationContext as ZazaMovingApplication).startup.color.seed.toInt())
                .setContentTitle(content.first)
                .setContentText(content.second)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content.second))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(ALERT_TIMEOUT_MILLIS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            manager.notify(ALERT_NOTIFICATION_ID, notification)
        }

        private const val ALERT_TIMEOUT_MILLIS = 10 * 60_000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, NavigationService::class.java))
            } catch (e: RuntimeException) {
                // Android no deja arrancarlo desde segundo plano: se navega sin notificación.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NavigationService::class.java))
        }

        private fun ensureChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.nav_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.nav_channel_detail)
                setShowBadge(false)
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
