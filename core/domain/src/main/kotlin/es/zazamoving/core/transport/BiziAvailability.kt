package es.zazamoving.core.transport

/**
 * Escala de disponibilidad para colorear una estación Bizi, en bicis o en
 * anclajes libres según lo que busque el usuario (coger o dejar).
 */
enum class AvailabilityLevel { OUT_OF_SERVICE, NONE, LOW, GOOD }

object BiziAvailability {
    /** Por debajo de este número se considera escaso. */
    const val LOW_THRESHOLD = 3

    fun forBikes(station: BiziStation): AvailabilityLevel = level(station, station.bikesAvailable)

    fun forDocks(station: BiziStation): AvailabilityLevel = level(station, station.docksAvailable)

    private fun level(station: BiziStation, count: Int): AvailabilityLevel = when {
        !station.inService -> AvailabilityLevel.OUT_OF_SERVICE
        count <= 0 -> AvailabilityLevel.NONE
        count < LOW_THRESHOLD -> AvailabilityLevel.LOW
        else -> AvailabilityLevel.GOOD
    }
}
