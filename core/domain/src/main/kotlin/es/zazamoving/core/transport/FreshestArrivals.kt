package es.zazamoving.core.transport

/**
 * Recuerda, por parada, la respuesta más reciente vista según [StopArrivals.updatedAt].
 *
 * La API del tranvía tiene varios servidores detrás: durante el medio minuto
 * siguiente a cada actualización, unas peticiones reciben los tiempos nuevos y
 * otras los del minuto anterior. Sin esto, sincronizar podía pasar de "1 min" a
 * "2 min", o de ">>" otra vez a "1 min".
 */
class FreshestArrivals(private val capacity: Int = 64) {

    private val newest = object : LinkedHashMap<StopKey, StopArrivals>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StopKey, StopArrivals>?) = size > capacity
    }

    /**
     * `true` si [arrivals] es más vieja que otra ya vista de la misma parada. Si
     * no lo es (o no trae hora), pasa a ser la más reciente.
     */
    @Synchronized
    fun isStale(arrivals: StopArrivals): Boolean {
        val time = arrivals.updatedAt ?: return false
        val known = newest[arrivals.key]?.updatedAt
        if (known != null && time < known) return true
        newest[arrivals.key] = arrivals
        return false
    }

    /** La respuesta más reciente vista de [key], si hay. */
    @Synchronized
    fun newest(key: StopKey): StopArrivals? = newest[key]
}
