package es.zazamoving.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.Outcome
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.common.Texts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.util.Date

/**
 * Widget de una parada o estación favorita: próximas llegadas de bus o
 * tranvía, o bicis y anclajes libres de una Bizi.
 *
 * Android sólo actualiza los widgets cada 30 min como mucho (ver
 * xml/widget_stop_info.xml), así que lleva un botón para leer al momento y
 * la hora de la última lectura, para saber cuánto fiarse de los minutos.
 */
class StopWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refreshAsync(context, ids)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) refreshAsync(context, intArrayOf(id))
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) = StopWidget.forget(context, ids)

    /** Lee fuera del hilo principal; goAsync da al receptor unos 10 s, de sobra con el límite de lectura. */
    private fun refreshAsync(context: Context, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                StopWidget.refresh(context.applicationContext, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "es.zazamoving.widget.REFRESH"
    }
}

object StopWidget {

    private const val PREFS = "stop_widgets"
    private const val READ_TIMEOUT_MILLIS = 8_000L
    private const val AT_STOP = ">>"
    private val ROWS = listOf(
        Row(R.id.row1, R.id.line1, R.id.dest1, R.id.time1),
        Row(R.id.row2, R.id.line2, R.id.dest2, R.id.time2),
        Row(R.id.row3, R.id.line3, R.id.dest3, R.id.time3),
        Row(R.id.row4, R.id.line4, R.id.dest4, R.id.time4),
    )

    private class Row(val root: Int, val line: Int, val destination: Int, val time: Int)

    /** La parada del widget. (Si quedó una lista "a|b" de una versión de prueba, la primera.) */
    fun stopOf(context: Context, id: Int): StopKey? =
        prefs(context).getString(id.toString(), null)?.substringBefore('|')?.let(StopKey::decode)

    fun assign(context: Context, id: Int, key: StopKey) = prefs(context).edit { putString(id.toString(), key.encode()) }

    fun forget(context: Context, ids: IntArray) = prefs(context).edit { ids.forEach { remove(it.toString()) } }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Enseña "leyendo" y lee y pinta todos los widgets a la vez. */
    suspend fun refresh(context: Context, ids: IntArray) = coroutineScope {
        val manager = AppWidgetManager.getInstance(context)
        ids.map { id ->
            async {
                manager.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_stop).apply { showProgress(true) })
                manager.updateAppWidget(id, render(context, id))
            }
        }.awaitAll()
        Unit
    }

    private suspend fun render(context: Context, id: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_stop)
        views.setOnClickPendingIntent(R.id.refresh, refreshIntent(context, id))
        val key = stopOf(context, id)
        val container = context.appContainer
        val stop = key?.let { container.stopRepository.stop(it).first() }
        if (key == null || stop == null) return views.message(context.getString(R.string.widget_no_stop))
        views.setOnClickPendingIntent(R.id.widget_root, openIntent(context, id, key))
        views.setImageViewResource(R.id.mode_icon, widgetIcon(stop.mode))
        views.setInt(R.id.mode_icon, "setColorFilter", ContextCompat.getColor(context, ModeStyle.color(stop.mode)))
        views.setTextViewText(R.id.name, stop.name)
        views.updated(context)

        if (stop is BiziStation) {
            // Las bicis salen del listado de estaciones: se refresca (si tiene más de un minuto) y se vuelve a leer.
            withTimeoutOrNull(READ_TIMEOUT_MILLIS) { container.stopRepository.refresh(setOf(TransportMode.BIZI), force = false) }
            return views.bizi(context, container.stopRepository.stop(key).first() as? BiziStation ?: stop)
        }
        return when (val outcome = withTimeoutOrNull(READ_TIMEOUT_MILLIS) { container.arrivalsRepository.arrivals(stop) }) {
            is Outcome.Success -> views.arrivals(context, stop, outcome.value.sorted())
            is Outcome.Failure -> views.message(Texts.shortError(context, outcome.error))
            null -> views.message(context.getString(R.string.widget_timeout))
        }
    }

    private fun RemoteViews.arrivals(context: Context, stop: Stop, list: List<Arrival>): RemoteViews {
        if (list.isEmpty()) return message(context.getString(R.string.arrivals_empty))
        val color = ContextCompat.getColor(context, ModeStyle.color(stop.mode))
        list.zip(ROWS).forEach { (arrival, row) ->
            setViewVisibility(row.root, View.VISIBLE)
            setTextViewText(row.line, arrival.line)
            setTextColor(row.line, color)
            setTextViewText(row.destination, arrival.destination)
            // En la parada: ">>", que cabe en cualquier tamaño (el lector de pantalla dice el texto entero).
            val estimate = Texts.estimate(context, arrival.estimate)
            setTextViewText(row.time, if (arrival.estimate == ArrivalEstimate.AtStop) AT_STOP else estimate)
            setContentDescription(row.time, estimate)
        }
        return this
    }

    private fun RemoteViews.bizi(context: Context, station: BiziStation): RemoteViews {
        if (!station.inService) return message(context.getString(R.string.bizi_out_of_service))
        val number = NumberFormat.getIntegerInstance()
        setViewVisibility(R.id.bizi, View.VISIBLE)
        setTextViewText(R.id.bikes, number.format(station.bikesAvailable))
        setTextViewText(R.id.docks, number.format(station.docksAvailable))
        setContentDescription(R.id.bizi, Texts.biziCounts(context, station, docksFirst = false))
        return this
    }

    private fun RemoteViews.message(text: String): RemoteViews {
        setViewVisibility(R.id.message, View.VISIBLE)
        setTextViewText(R.id.message, text)
        return this
    }

    private fun RemoteViews.updated(context: Context) {
        val time = DateFormat.getTimeFormat(context).format(Date())
        setTextViewText(R.id.updated, time)
        setContentDescription(R.id.refresh, context.getString(R.string.widget_updated, time) + ". " + context.getString(R.string.refresh))
    }

    private fun RemoteViews.showProgress(loading: Boolean) {
        setViewVisibility(R.id.progress, if (loading) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.refresh_icon, if (loading) View.INVISIBLE else View.VISIBLE)
    }

    private fun widgetIcon(mode: TransportMode) = when (mode) {
        TransportMode.BUS -> R.drawable.ic_widget_bus
        TransportMode.TRAM -> R.drawable.ic_widget_tram
        TransportMode.BIZI -> R.drawable.ic_widget_bizi
    }

    private fun refreshIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, StopWidgetProvider::class.java)
            .setAction(StopWidgetProvider.ACTION_REFRESH)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Tocar el widget abre la app en la ficha de la parada. */
    private fun openIntent(context: Context, id: Int, key: StopKey): PendingIntent = PendingIntent.getActivity(
        context,
        id,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(MainActivity.EXTRA_STOP, key.encode())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
