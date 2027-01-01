package es.zazamoving.core.journey

/**
 * Ritmo al andar. Cambia los minutos a pie y, con ellos, qué ruta sale mejor.
 * [metersPerSecond] null = el que usa Transitous por defecto (unos 1,2 m/s).
 * Lento: 3,2 km/h; rápido: 5,4 km/h.
 */
enum class WalkingPace(val metersPerSecond: Double?) {
    SLOW(0.9),
    NORMAL(null),
    BRISK(1.5),
    ;

    /** La velocidad de verdad: "normal" es la que usan por defecto Transitous y el planificador de bus (1,2 m/s). */
    val effectiveMetersPerSecond: Double get() = metersPerSecond ?: DEFAULT_METERS_PER_SECOND

    val kmPerHour: Double get() = effectiveMetersPerSecond * 3.6

    /** Minutos por kilómetro, redondeados. */
    val minutesPerKm: Int get() = Math.round(1000 / effectiveMetersPerSecond / 60).toInt()

    companion object {
        const val DEFAULT_METERS_PER_SECOND = 1.2
    }
}

/**
 * Preferencias que cambian el cálculo de rutas. [accessible]: caminos sin
 * escaleras (perfil de silla de ruedas de Transitous), también para carritos.
 */
data class PlanOptions(
    val pace: WalkingPace = WalkingPace.NORMAL,
    val accessible: Boolean = false,
    /** Tramos en Bizi por carril bici siempre que se pueda (ver [BikeLanes]). */
    val preferBikeLanes: Boolean = true,
)
