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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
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
import es.zazamoving.core.designsystem.R as DR
import es.zazamoving.core.ui.R as UiR

/** Lo que enseña la notificación, y sus botones de vuelta a la app. */
object NavigationStatus {
    /** El botón de la tarjeta, también en la notificación (se puede usar sin desbloquear). */
    enum class QuickAction { BOARD_BIKE, BOARD_BUS, BOARD_TRAM, LEAVE_BIKE }

    /**
     * [chronometerSince]: con la bici cogida, desde cuándo (la notificación
     * cuenta el tiempo sola). [legs]: modo y duración de cada tramo (la barra
     * por tramos de Android 16); [legIndex], el tramo en el que se va.
     */
    data class Shown(
        val text: NavText,
        val progressPercent: Int,
        val chronometerSince: Long? = null,
        val action: QuickAction? = null,
        val legs: List<Pair<LegMode, Long>> = emptyList(),
        val legIndex: Int = 0,
    )

    private val _state = MutableStateFlow<Shown?>(null)
    val state: StateFlow<Shown?> = _state.asStateFlow()

    private val _quickActions = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val quickActions: SharedFlow<Unit> = _quickActions.asSharedFlow()

    /** La app está a la vista (también sobre la pantalla de bloqueo): los avisos que ya se ven en el mapa no suenan. */
    @Volatile
    var appVisible = false

    fun update(value: Shown?) {
        _state.value = value
    }

    internal fun requestQuickAction() {
        _quickActions.tryEmit(Unit)
    }
}

/**
 * Servicio en primer plano mientras se navega: la notificación y la app viva con la
 * pantalla apagada. La ubicación la pide la app, no el servicio.
 */
class NavigationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var updates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_QUICK) {
            NavigationStatus.requestQuickAction()
            // Sin navegación en marcha (la app se cerró), el servicio no tiene nada que hacer.
            if (NavigationStatus.state.value == null) stopSelf()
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
        // "Terminar" no termina sin más: abre la app, que pregunta (o pide desbloquear). Así no se corta sin querer.
        val end = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_END_NAVIGATION).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = shown?.text
        val mode = text?.mode ?: LegMode.WALK
        val since = shown?.chronometerSince
        val detail = text?.details?.joinToString(" · ").orEmpty()
        // Arriba, junto al nombre de la app: lo gastado en Bizi y la hora de llegada.
        val header = listOfNotNull(text?.biziCost, text?.let { NavTexts.arrival(this, it) }).joinToString(" · ")
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(DR.drawable.ic_stat_navigation)
            // El color del tema elegido en ajustes, como el resto de la app.
            .setColor((application as ZazaMovingApplication).startup.color.seed.toInt())
            .setLargeIcon(modeBadge(mode))
            .setContentTitle(text?.instruction ?: getString(UiR.string.nav_channel))
            .setContentText(detail)
            .setSubText(header.ifEmpty { null })
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            // Con la bici cogida, el cronómetro corre en la notificación (también en la pantalla de bloqueo).
            .setShowWhen(since != null)
            .setUsesChronometer(since != null)
            .setWhen(since ?: System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // Android 16: se queda arriba en la pantalla de bloqueo y con una píldora en la barra de estado.
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(text?.chip)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && shown != null && shown.legs.isNotEmpty()) {
            // La barra por tramos, cada uno de su color, con el icono del modo avanzando por ella.
            val segments = shown.legs.map { (legMode, millis) ->
                NotificationCompat.ProgressStyle.Segment((millis / 1_000).toInt().coerceAtLeast(1))
                    .setColor(ContextCompat.getColor(this, JourneyViews.color(legMode)))
            }
            val total = segments.sumOf { it.length }
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(segments)
                    .setProgress(total * shown.progressPercent / 100)
                    .setProgressTrackerIcon(IconCompat.createWithBitmap(modeBadge(mode))),
            )
            // Con esta barra no cabe un texto largo: lo de las paradas va en la misma línea.
            text?.stopsLine?.let { builder.setContentText(listOf(detail, it).filter { part -> part.isNotEmpty() }.joinToString(" · ")) }
        } else {
            val expanded = listOfNotNull(detail.ifEmpty { null }, text?.stopsLine).joinToString("\n")
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
                .setProgress(100, shown?.progressPercent ?: 0, shown == null)
        }
        shown?.action?.let { action ->
            val quick = PendingIntent.getService(
                this, 2,
                Intent(this, NavigationService::class.java).setAction(ACTION_QUICK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val (label, icon) = when (action) {
                NavigationStatus.QuickAction.BOARD_BIKE -> UiR.string.nav_board_bike to JourneyViews.icon(LegMode.BIZI)
                NavigationStatus.QuickAction.BOARD_BUS -> UiR.string.nav_board_bus to JourneyViews.icon(LegMode.BUS)
                NavigationStatus.QuickAction.BOARD_TRAM -> UiR.string.nav_board_tram to JourneyViews.icon(LegMode.TRAM)
                NavigationStatus.QuickAction.LEAVE_BIKE -> UiR.string.nav_leave_bike to DR.drawable.ic_parking
            }
            builder.addAction(icon, getString(label), quick)
        }
        builder.addAction(DR.drawable.ic_close, getString(UiR.string.nav_stop), end)
        return builder.build()
    }

    /** El icono del modo en un círculo de su color, igual que en los tramos de la ruta. */
    private fun modeBadge(mode: LegMode): Bitmap {
        val size = (48 * resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(this@NavigationService, JourneyViews.color(mode)) }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val icon = ContextCompat.getDrawable(this, JourneyViews.icon(mode))!!.mutate()
        icon.setTint(Color.WHITE)
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        return bitmap
    }

    companion object {
        /**
         * Importancia normal (antes baja, canal "navigation"): las silenciosas
         * muchos móviles las esconden en la pantalla de bloqueo. Sigue sin sonar.
         */
        private const val CHANNEL_ID = "navigation_now"
        private const val OLD_CHANNEL_ID = "navigation"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_QUICK = "es.zazamoving.navigation.QUICK"
        private const val ALERTS_CHANNEL_ID = "trip_alerts"
        private const val ALERT_NOTIFICATION_ID = 43

        /**
         * Un aviso que sí suena y vibra (la notificación de navegación es
         * silenciosa): el cronómetro de la Bizi o "bajas en la próxima".
         */
        fun alert(context: Context, content: Pair<String, String>) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(ALERTS_CHANNEL_ID, context.getString(UiR.string.trip_alerts_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(UiR.string.trip_alerts_channel_detail)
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
                .setSmallIcon(DR.drawable.ic_stat_navigation)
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
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL_ID, context.getString(UiR.string.nav_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(UiR.string.nav_channel_detail)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
            manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        }
    }
}
