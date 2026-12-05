package es.zazamoving.core.transport

import es.zazamoving.core.geo.Coordinates

/**
 * Identificador estable de una parada en toda la aplicación: el modo más el
 * identificador que da la API (`"279"`, `"tuzsa-688"`, `"202"`).
 */
data class StopKey(val mode: TransportMode, val apiId: String) {
    /** Forma serializada, p. ej. para favoritos y argumentos de fragmentos. */
    fun encode(): String = "${mode.name}:$apiId"

    companion object {
        fun decode(value: String): StopKey? {
            val separator = value.indexOf(':')
            if (separator <= 0) return null
            val mode = TransportMode.entries.firstOrNull { it.name == value.substring(0, separator) } ?: return null
            val id = value.substring(separator + 1)
            return if (id.isEmpty()) null else StopKey(mode, id)
        }
    }
}

/** Una parada, estación o poste de cualquier modo. */
sealed interface Stop {
    val key: StopKey
    val name: String
    val position: Coordinates
    val mode: TransportMode get() = key.mode

    /** Líneas que pasan (vacío en Bizi). */
    val lines: List<String>
}

/** Estación Bizi con su disponibilidad en el momento de la lectura. */
data class BiziStation(
    override val key: StopKey,
    /** Número de estación tal como lo pinta el tótem: "193". */
    val number: String?,
    override val name: String,
    override val position: Coordinates,
    val bikesAvailable: Int,
    val docksAvailable: Int,
    val inService: Boolean,
    /** Hora local de Zaragoza que da la API (`2026-11-28T19:06:09`), sin zona. */
    val lastUpdated: String?,
) : Stop {
    override val lines: List<String> get() = emptyList()
    val totalDocks: Int get() = bikesAvailable + docksAvailable
}

/** Poste de autobús. */
data class BusStop(
    override val key: StopKey,
    /** Número de poste, el que se usa en Avanza y en la marquesina: "688". */
    val number: String,
    override val name: String,
    override val position: Coordinates,
    override val lines: List<String>,
) : Stop {
    /**
     * Poste de un bus de barrio rural (`rural-330`). Su número puede
     * coincidir con el de un poste urbano, así que nunca se pregunta a Avanza
     * por él: daría los tiempos de otro poste.
     */
    val isRural: Boolean get() = key.apiId.startsWith("rural-")
}

/** Parada de tranvía (un sentido: cada andén tiene su propio id). */
data class TramStop(
    override val key: StopKey,
    override val name: String,
    override val position: Coordinates,
    override val lines: List<String>,
) : Stop {
    /** Hacia dónde va el tranvía que para en este andén. */
    val direction: TramDirection? get() = TramDirection.ofPlatform(key.apiId)
}

/**
 * Los dos sentidos de la línea 1. Cada parada tiene dos andenes con nombre
 * idéntico; el id del portal los distingue por su última cifra: impar hacia
 * Mago de Oz (101, 1311, 2101…), par hacia Avenida de la Academia (102, 1312,
 * 2502…), según el campo `destinos` de cada parada.
 */
enum class TramDirection {
    MAGO_DE_OZ,
    AVENIDA_ACADEMIA,
    ;

    companion object {
        fun ofPlatform(apiId: String): TramDirection? {
            val last = apiId.lastOrNull()?.digitToIntOrNull() ?: return null
            return if (last % 2 == 1) MAGO_DE_OZ else AVENIDA_ACADEMIA
        }
    }
}

/** Las estaciones Bizi por su número ("105"), que es el que usan también las rutas de Transitous. */
fun biziByNumber(stops: List<Stop>): Map<String, BiziStation> =
    stops.filterIsInstance<BiziStation>().mapNotNull { station -> station.number?.let { it to station } }.toMap()
