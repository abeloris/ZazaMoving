package es.zazamoving.core.navigation

import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.LegMode

/**
 * "Ya voy en el vehículo": lo confirma la persona con un botón (he cogido la
 * bici, estoy en el bus o en el tranvía). Con el GPS sólo se adivina: andar
 * junto a la vía del tranvía parece ir en él, y no se sabe si se ha cogido
 * el bus de la hora o el siguiente. Confirmado, el tramo ya no vuelve a
 * "esperando", el cronómetro de la Bizi cuenta desde aquí y las horas de
 * bajada salen de cuándo se subió de verdad.
 */
data class Onboard(val legIndex: Int, val mode: LegMode, val sinceMillis: Long) {
    fun encode(): String = "$legIndex|${mode.name}|$sinceMillis"

    companion object {
        fun decode(text: String?): Onboard? {
            val parts = text?.split('|')?.takeIf { it.size == 3 } ?: return null
            val leg = parts[0].toIntOrNull() ?: return null
            val mode = LegMode.entries.firstOrNull { it.name == parts[1] } ?: return null
            val since = parts[2].toLongOrNull() ?: return null
            return Onboard(leg, mode, since)
        }
    }
}

object Boarding {
    /** Andando hacia la parada o estación, el botón sale a menos de esto. */
    const val NEAR_METERS = 250.0

    /**
     * El tramo en vehículo que el botón confirmaría ahora, o null si no toca:
     * el tramo actual si es en vehículo y aún no se ha confirmado, o el
     * siguiente si se está llegando andando a donde empieza.
     */
    fun target(journey: Journey, progress: NavProgress?, onboard: Onboard?): Int? {
        progress ?: return null
        if (progress.phase == NavPhase.ARRIVED) return null
        val legs = journey.legs
        val index = progress.legIndex
        val current = legs.getOrNull(index) ?: return null
        if (current.mode.isVehicle) return index.takeIf { onboard?.legIndex != index }
        val next = legs.getOrNull(index + 1) ?: return null
        if (!next.mode.isVehicle || onboard?.legIndex == index + 1) return null
        val remaining = progress.metersToLegEnd
        return (index + 1).takeIf { remaining == null || remaining < NEAR_METERS }
    }
}

/** Bici, bus o tranvía: tramos en los que se va "a bordo". */
val LegMode.isVehicle: Boolean get() = this == LegMode.BIZI || this == LegMode.BUS || this == LegMode.TRAM

/** El abono de Bizi de la persona: cambia lo que cuesta cada tramo de tiempo. */
enum class BiziPass { YEAR_OR_MONTH, DAY, SINGLE }

/**
 * Lo que cuesta un uso de Bizi según su duración (tarifas 2026,
 * bizi.zaragoza.es/tarifas): la primera media hora (gratis con abono anual o
 * mensual, 0,50 € con el de día, 1 € el viaje suelto), de media hora a la hora
 * otro tanto (0,50 € o 1 €) y, pasada la hora, 5 € cada media hora o fracción.
 */
object BiziFare {
    const val BAND_MINUTES = 30
    const val LATE_BAND_CENTS = 500

    /** Avisa con estos minutos de antelación antes de que empiece a cobrar más. */
    const val WARN_BEFORE_MINUTES = 5

    fun firstBandCents(pass: BiziPass): Int = when (pass) {
        BiziPass.YEAR_OR_MONTH -> 0
        BiziPass.DAY -> 50
        BiziPass.SINGLE -> 100
    }

    fun secondBandCents(pass: BiziPass): Int = when (pass) {
        BiziPass.YEAR_OR_MONTH, BiziPass.DAY -> 50
        BiziPass.SINGLE -> 100
    }

    /** Lo que cuesta empezar la franja [band] (0 = la primera media hora). */
    fun bandCents(pass: BiziPass, band: Int): Int = when (band) {
        0 -> firstBandCents(pass)
        1 -> secondBandCents(pass)
        else -> LATE_BAND_CENTS
    }

    /** La franja en la que se está (0 hasta los 30 min, 1 hasta la hora…). Justo en el minuto 30 aún es la 0. */
    fun band(elapsedMillis: Long): Int {
        if (elapsedMillis <= 0) return 0
        val bandMillis = BAND_MINUTES * 60_000L
        return ((elapsedMillis - 1) / bandMillis).toInt()
    }

    /** Lo que se lleva gastado en este uso, en céntimos. */
    fun costCents(pass: BiziPass, elapsedMillis: Long): Int = (0..band(elapsedMillis)).sumOf { bandCents(pass, it) }

    /**
     * Un aviso del cronómetro: [soon] cinco minutos antes de que empiece la
     * franja [band], o al empezar; [addedCents] lo que suma esa franja y
     * [totalCents] lo que se llevará gastado con ella.
     */
    data class Warning(val atMinutes: Int, val band: Int, val soon: Boolean, val addedCents: Int, val totalCents: Int) {
        /** Se acaba lo gratis (sólo con abono anual o mensual). */
        val endsFree: Boolean get() = band == 1 && totalCents == addedCents
    }

    /** Los avisos hasta [untilMinutes]: antes y al empezar cada franja que cobra algo. */
    fun warnings(pass: BiziPass, untilMinutes: Int): List<Warning> {
        val result = mutableListOf<Warning>()
        var band = 1
        while (band * BAND_MINUTES - WARN_BEFORE_MINUTES <= untilMinutes) {
            val start = band * BAND_MINUTES
            val added = bandCents(pass, band)
            val total = (0..band).sumOf { bandCents(pass, it) }
            if (added > 0) {
                result += Warning(start - WARN_BEFORE_MINUTES, band, soon = true, added, total)
                result += Warning(start, band, soon = false, added, total)
            }
            band++
        }
        return result.filter { it.atMinutes <= untilMinutes }
    }

    /** El aviso que toca dar ahora: el último ya alcanzado que no se dio (null si ninguno). */
    fun due(pass: BiziPass, elapsedMillis: Long, lastGivenMinutes: Int): Warning? {
        val minutes = (elapsedMillis / 60_000).toInt()
        return warnings(pass, minutes).lastOrNull { it.atMinutes > lastGivenMinutes }
    }

    /** "0,50 €", "5 €", "10,50 €". */
    fun format(cents: Int): String = if (cents % 100 == 0) "${cents / 100} €" else "%d,%02d €".format(cents / 100, cents % 100)
}
