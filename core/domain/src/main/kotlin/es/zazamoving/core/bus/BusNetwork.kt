package es.zazamoving.core.bus

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geo.Polyline
import es.zazamoving.core.lenientJson
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * La red de autobús urbano: qué postes recorre cada línea, en qué orden y
 * cuánto tarda entre ellos, más su frecuencia por hora. Sale del GTFS de
 * Avanza Zaragoza con `tools/bus_network.py` y va dentro de la app
 * (`assets/bus/network.json`).
 *
 * No lleva horarios exactos: las horas salen de los tiempos de llegada en
 * directo de cada poste, y la frecuencia sólo se usa cuando no los hay.
 */
class BusNetwork(
    /** Versión del GTFS del que sale ("20260623_AUZSA_Y_TRANVIA"). */
    val version: String,
    val stops: Map<String, NetworkStop>,
    val patterns: List<Pattern>,
) {
    data class NetworkStop(val number: String, val name: String, val position: Coordinates)

    /** Un recorrido de una línea en un sentido (las líneas tienen variantes cortas). */
    class Pattern(
        val line: String,
        val headsign: String,
        /** Números de poste en orden. */
        val stops: List<String>,
        /** Segundos desde la cabecera hasta cada poste. */
        val times: List<Int>,
        private val encodedShape: String,
        /** Índice de [shape] donde está cada poste. */
        private val cuts: List<Int>,
        private val headway: Map<DayType, List<Int>>,
        /** Color oficial de la línea, `RRGGBB` (vacío si el GTFS no lo da). */
        val color: String = "",
    ) {
        /** El trazado tal cual viene codificado: sirve para ver si dos recorridos son el mismo. */
        val shapeKey: String get() = encodedShape

        val shape: List<Coordinates> by lazy { Polyline.decode(encodedShape, 5) }

        /** El trazado entre dos postes del recorrido (índices de [stops]). */
        fun shapeBetween(from: Int, to: Int): List<Coordinates> {
            val points = shape
            val start = cuts.getOrNull(from)?.coerceIn(0, points.size) ?: 0
            val end = cuts.getOrNull(to)?.coerceIn(start, points.size - 1) ?: (points.size - 1)
            return if (points.isEmpty()) emptyList() else points.subList(start, end + 1)
        }

        /**
         * Minutos entre buses que salen de cabecera a la [hour] (0–27: las
         * 24–27 son la madrugada siguiente, como en GTFS) del [day]; 0 si no hay.
         */
        fun headwayMinutes(day: DayType, hour: Int): Int = headway[day]?.getOrNull(hour) ?: 0
    }

    enum class DayType {
        WEEKDAY,
        SATURDAY,
        SUNDAY,
        ;

        companion object {
            fun of(date: LocalDate): DayType = when (date.dayOfWeek) {
                DayOfWeek.SATURDAY -> SATURDAY
                DayOfWeek.SUNDAY -> SUNDAY
                else -> WEEKDAY
            }
        }
    }

    companion object {
        fun parse(json: String): Outcome<BusNetwork> {
            val dto = try {
                lenientJson.decodeFromString(NetworkDto.serializer(), json)
            } catch (e: Exception) {
                return Outcome.Failure(DataError.MalformedResponse(e.message ?: "red de bus"))
            }
            val stops = dto.stops.mapNotNull { (number, values) ->
                val lat = (values.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lon = (values.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val name = (values.getOrNull(2) as? JsonPrimitive)?.contentOrNull.orEmpty()
                number to NetworkStop(number, name, Coordinates(lat, lon))
            }.toMap()
            val patterns = dto.patterns
                .filter { it.stops.size >= 2 && it.stops.size == it.times.size && it.stops.all { s -> s in stops } }
                .map { p ->
                    Pattern(
                        line = p.line,
                        headsign = p.headsign,
                        stops = p.stops,
                        times = p.times,
                        encodedShape = p.shape,
                        cuts = p.cuts,
                        headway = mapOf(
                            DayType.WEEKDAY to p.headway["wd"].orEmpty(),
                            DayType.SATURDAY to p.headway["sa"].orEmpty(),
                            DayType.SUNDAY to p.headway["su"].orEmpty(),
                        ),
                        color = p.color,
                    )
                }
            return Outcome.Success(BusNetwork(dto.version, stops, patterns))
        }
    }
}

@Serializable
internal data class NetworkDto(
    val version: String = "",
    /** Poste -> [lat, lon, nombre]. */
    val stops: Map<String, JsonArray> = emptyMap(),
    val patterns: List<PatternDto> = emptyList(),
)

@Serializable
internal data class PatternDto(
    val line: String = "",
    val headsign: String = "",
    val stops: List<String> = emptyList(),
    val times: List<Int> = emptyList(),
    val shape: String = "",
    val cuts: List<Int> = emptyList(),
    val headway: Map<String, List<Int>> = emptyMap(),
    val color: String = "",
)
