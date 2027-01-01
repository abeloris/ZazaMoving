package es.zazamoving.core.transport

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Los minutos del tranvía descontando lo que ha pasado desde que se calcularon.
 *
 * El Ayuntamiento los calcula en el segundo :01 de cada minuto, los publica
 * 15–40 s después y no los cambia hasta el minuto siguiente: leídos tal cual,
 * llegan con 30–90 s de retraso y el tranvía parecía ir un minuto tarde.
 */
object ArrivalAge {
    /** Más que esto es un reloj mal puesto (el del móvil o el del servidor), no un dato viejo: no se toca. */
    private val MAX_AGE: Duration = Duration.ofMinutes(10)

    /**
     * [arrivals] vistas a la hora [now] (de Zaragoza). Cada "N min" se toma como
     * el centro de su minuto (N min y medio), así que sólo baja cuando el dato
     * tiene más de medio minuto. Lo que ya estaba "en la parada" se queda así.
     */
    fun at(arrivals: StopArrivals, now: LocalDateTime): StopArrivals {
        val updated = arrivals.updatedAt ?: return arrivals
        val age = Duration.between(updated, now)
        if (age.isNegative || age > MAX_AGE) return arrivals
        val ageSeconds = age.seconds
        if (ageSeconds < SECONDS_PER_MINUTE / 2) return arrivals
        return arrivals.copy(
            arrivals = arrivals.arrivals.map { arrival ->
                val estimate = arrival.estimate as? ArrivalEstimate.InMinutes ?: return@map arrival
                val left = (estimate.minutes * SECONDS_PER_MINUTE + SECONDS_PER_MINUTE / 2 - ageSeconds) / SECONDS_PER_MINUTE
                arrival.copy(estimate = ArrivalEstimate.InMinutes(left.toInt().coerceAtLeast(0)))
            },
        )
    }

    /** Lo mismo con la hora del reloj del móvil. */
    fun at(arrivals: StopArrivals, nowMillis: Long): StopArrivals =
        at(arrivals, LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZARAGOZA))

    private val ZARAGOZA: ZoneId = ZoneId.of("Europe/Madrid")

    private const val SECONDS_PER_MINUTE = 60L
}
