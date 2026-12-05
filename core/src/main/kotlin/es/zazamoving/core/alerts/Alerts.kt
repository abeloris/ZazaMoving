package es.zazamoving.core.alerts

import es.zazamoving.core.lenientJson
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TramStop
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Los avisos leídos de cada fuente y cuándo se leyeron. Se guarda entero en
 * disco: al abrir la app se ven al momento, sin esperar a la red (el RSS de
 * Avanza tarda más de 10 s).
 */
@Serializable
data class AlertsSnapshot(
    val alerts: List<ServiceAlert> = emptyList(),
    val fetchedAt: Map<AlertSource, Long> = emptyMap(),
) {
    fun of(source: AlertSource): List<ServiceAlert> = alerts.filter { it.source == source }

    /** Cambia los avisos de una fuente; las demás se quedan como estaban. */
    fun replace(source: AlertSource, fresh: List<ServiceAlert>, atMillis: Long): AlertsSnapshot = copy(
        alerts = alerts.filterNot { it.source == source } + fresh,
        fetchedAt = fetchedAt + (source to atMillis),
    )

    fun encode(): String = lenientJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): AlertsSnapshot {
            if (text.isNullOrBlank()) return AlertsSnapshot()
            return try {
                lenientJson.decodeFromString(serializer(), text)
            } catch (e: SerializationException) {
                AlertsSnapshot()
            } catch (e: IllegalArgumentException) {
                AlertsSnapshot()
            }
        }
    }
}

/** Qué avisos enseñar, y dónde. Sin Android: se prueba en la JVM. */
object Alerts {

    private const val DAY = 24 * 60 * 60 * 1000L

    /** Avanza no pone fecha de fin: una alteración se da por pasada al mes de publicarse. */
    const val BUS_MAX_AGE_MILLIS = 30 * DAY

    /** En la ficha de un poste, sólo las recientes: las de hace semanas suelen estar ya resueltas. */
    const val BUS_STOP_MAX_AGE_MILLIS = 14 * DAY

    /** Lo que se cuenta como "nuevo" en la pestaña. */
    const val NEW_MAX_AGE_MILLIS = 3 * DAY

    /** Las vigentes, en el orden en que se enseñan: tranvía y bus (más recientes antes). */
    fun active(snapshot: AlertsSnapshot, nowMillis: Long): List<ServiceAlert> {
        val tram = snapshot.of(AlertSource.TRAM)
        val bus = snapshot.of(AlertSource.BUS)
            .filter { isRecent(it, nowMillis, BUS_MAX_AGE_MILLIS) }
            .sortedByDescending { it.publishedAt ?: 0L }
        return tram + bus
    }

    /** Los avisos que tocan a una parada: los del tranvía o los de sus líneas de bus. */
    fun forStop(stop: Stop, active: List<ServiceAlert>, nowMillis: Long): List<ServiceAlert> = active.filter { alert ->
        when (alert.source) {
            AlertSource.TRAM -> stop is TramStop
            AlertSource.BUS -> stop is BusStop && !stop.isRural &&
                affects(alert, stop.lines) && isRecent(alert, nowMillis, BUS_STOP_MAX_AGE_MILLIS)
        }
    }

    /** Si el aviso nombra alguna de [lines]. */
    fun affects(alert: ServiceAlert, lines: Collection<String>): Boolean =
        alert.lines.any { line -> lines.any { it.equals(line, ignoreCase = true) } }

    /**
     * Los que merecen la marca de "nuevo" en la pestaña: incidencias del
     * tranvía y alteraciones de bus de los últimos días.
     */
    fun worthNotifying(active: List<ServiceAlert>, nowMillis: Long): List<ServiceAlert> = active.filter {
        it.source == AlertSource.TRAM || (it.source == AlertSource.BUS && isRecent(it, nowMillis, NEW_MAX_AGE_MILLIS))
    }

    private fun isRecent(alert: ServiceAlert, nowMillis: Long, maxAge: Long): Boolean =
        alert.publishedAt == null || nowMillis - alert.publishedAt <= maxAge
}
