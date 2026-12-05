package es.zazamoving.core.transport

/**
 * Cada cuánto se vuelve a pedir cada listado: la disponibilidad de Bizi cambia
 * cada minuto; los postes de bus y las paradas de tranvía casi nunca.
 */
object Freshness {
    const val LIVE_MILLIS: Long = 60_000L
    private const val STATIC_MILLIS: Long = 24 * 60 * 60 * 1000L

    fun isStale(mode: TransportMode, lastRefreshMillis: Long?, nowMillis: Long): Boolean {
        val maxAge = if (mode == TransportMode.BIZI) LIVE_MILLIS else STATIC_MILLIS
        return lastRefreshMillis == null || nowMillis - lastRefreshMillis >= maxAge
    }
}
