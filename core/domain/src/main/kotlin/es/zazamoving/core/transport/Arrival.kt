package es.zazamoving.core.transport

import java.time.LocalDateTime

/** Próximo paso de un vehículo por una parada. */
data class Arrival(
    val line: String,
    val destination: String,
    val estimate: ArrivalEstimate,
    /** `true`/`false` si la fuente lo dice (Avanza marca los accesibles), `null` si no. */
    val accessible: Boolean? = null,
)

sealed interface ArrivalEstimate {
    /** Llega en tantos minutos (0 = inminente). */
    data class InMinutes(val minutes: Int) : ArrivalEstimate

    /** Está en la parada ahora mismo. */
    data object AtStop : ArrivalEstimate

    /** La fuente no da estimación; [raw] es su texto, por si sirve para depurar. */
    data class NoEstimate(val raw: String) : ArrivalEstimate
}

/**
 * De dónde salen los tiempos: la API municipal, la web de Avanza (respaldo del
 * bus) o el horario de Transitous (respaldo del tranvía, sin tiempo real).
 */
enum class ArrivalSource {
    CITY_API,
    AVANZA_WEB,
    TRANSITOUS_SCHEDULE,
    ;

    /** Horario previsto, no la posición real del vehículo. */
    val isSchedule: Boolean get() = this == TRANSITOUS_SCHEDULE
}

data class StopArrivals(
    val key: StopKey,
    val arrivals: List<Arrival>,
    /** Avisos de servicio (el tranvía publica incidencias por parada). */
    val messages: List<String>,
    val source: ArrivalSource,
    /**
     * Hora (de Zaragoza) a la que la fuente calculó los tiempos, si la da. El
     * tranvía la publica; sirve para descartar respuestas más viejas que las ya vistas.
     */
    val updatedAt: LocalDateTime? = null,
) {
    /** Las llegadas ordenadas: en la parada, luego por minutos, y las sin estimación al final. */
    fun sorted(): List<Arrival> = arrivals.sortedBy { sortWeight(it.estimate) }

    private fun sortWeight(estimate: ArrivalEstimate): Int = when (estimate) {
        ArrivalEstimate.AtStop -> -1
        is ArrivalEstimate.InMinutes -> estimate.minutes
        is ArrivalEstimate.NoEstimate -> Int.MAX_VALUE
    }
}
