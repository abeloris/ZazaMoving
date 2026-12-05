package es.zazamoving.core.zaragoza

/**
 * Direcciones de la API de datos abiertos del Ayuntamiento de Zaragoza
 * (https://www.zaragoza.es/sede/portal/datos-abiertos/api) y de las webs de
 * los operadores.
 *
 * Los listados están paginados con `rows` y `start`; el servidor no devuelve
 * más de [MAX_ROWS] filas por petición aunque se pidan más (los postes de bus
 * son ~1 300, así que hacen falta varias páginas). Con `fl` se piden sólo los
 * campos que se usan: Bizi pasa de ~250 KB a ~60 KB, y se pide cada minuto.
 */
object ZaragozaEndpoints {
    const val BASE = "https://www.zaragoza.es/sede/servicio/urbanismo-infraestructuras"
    const val MAX_ROWS = 500

    private const val BIZI_FIELDS = "id,title,address,estado,bicisDisponibles,anclajesDisponibles,geometry,lastUpdated"
    private const val BUS_FIELDS = "id,title,geometry"

    fun biziStations(start: Int = 0): String =
        "$BASE/estacion-bicicleta.json?rows=$MAX_ROWS&start=$start&fl=$BIZI_FIELDS"

    fun busStops(start: Int = 0): String =
        "$BASE/transporte-urbano/poste-autobus.json?rows=$MAX_ROWS&start=$start&fl=$BUS_FIELDS"

    /** Tiempos de llegada de un poste. [apiId] es el id completo: `tuzsa-688`. */
    fun busStopArrivals(apiId: String): String = "$BASE/transporte-urbano/poste-autobus/$apiId.json"

    /**
     * Todas las paradas del tranvía con sus tiempos y los mensajes de sus
     * paneles (unos 4 KB comprimido). `fl` no sirve aquí: `mensajes` y
     * `destinos` sólo salen con el listado completo.
     */
    fun tramStops(start: Int = 0): String = "$BASE/transporte-urbano/parada-tranvia.json?rows=$MAX_ROWS&start=$start"

    /** Recorrido de una línea de bus (trazados y postes): "35", "CI1", "501R1". */
    fun busLine(id: String): String = "$BASE/transporte-urbano/linea-autobus/$id.json"

    fun tramStop(id: String): String = "$BASE/transporte-urbano/parada-tranvia/$id.json"

    /**
     * Página de Avanza con los tiempos de un poste. Es la misma que enlaza el
     * campo `link` de cada poste urbano (los de barrio rural no tienen).
     */
    fun avanzaArrivals(stopNumber: String): String =
        "https://zaragoza-pasobus.avanzagrupo.com/frm_esquemaparadatime.php?poste=$stopNumber"

    /** RSS de "Alteraciones del servicio" de Avanza (desvíos, cortes, manifestaciones). Tarda 10–15 s. */
    const val AVANZA_ALERTS = "https://zaragoza.avanzagrupo.com/category/alteraciones-del-servicio/feed/"
}
