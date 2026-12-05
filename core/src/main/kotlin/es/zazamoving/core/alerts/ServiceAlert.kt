package es.zazamoving.core.alerts

import kotlinx.serialization.Serializable

/** De dónde sale un aviso. Cada fuente se pide y se guarda por separado. */
enum class AlertSource {
    /** Paneles de las paradas del tranvía (API municipal, en directo). */
    TRAM,

    /** "Alteraciones del servicio" de Avanza: desvíos, cortes, manifestaciones. */
    BUS,
}

/**
 * Un aviso de servicio: una incidencia del tranvía o un desvío de bus. Se
 * guarda en disco tal cual (por eso es serializable), para enseñarlo al
 * momento sin red.
 */
@Serializable
data class ServiceAlert(
    /** Único y estable entre lecturas: sirve para saber cuáles ya se han visto. */
    val id: String,
    val source: AlertSource,
    val title: String,
    val body: String,
    /** Líneas afectadas, si el texto las nombra ("32", "Ci1", "L1"). */
    val lines: List<String> = emptyList(),
    /** Página con todos los detalles (planos, paradas suprimidas). */
    val url: String? = null,
    /** Fecha de publicación (milisegundos), si la hay. */
    val publishedAt: Long? = null,
    /** Paradas donde se ve el aviso (tranvía), por nombre. */
    val stops: List<String> = emptyList(),
)
