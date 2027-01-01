package es.zazamoving.data.network

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.geocode.Photon
import es.zazamoving.core.zaragoza.BiziGbfs
import es.zazamoving.core.zaragoza.ZaragozaEndpoints

/** Una petición pequeña y representativa por servicio, para "Comprobar ahora". */
object ConnectionProbe {
    private const val PORTAL = ZaragozaEndpoints.BASE

    val urls: List<String> = listOf(
        BiziGbfs.STATION_STATUS,
        "$PORTAL/estacion-bicicleta.json?rows=1",
        "$PORTAL/transporte-urbano/poste-autobus.json?rows=1&fl=id",
        ZaragozaEndpoints.busStopArrivals("tuzsa-688"),
        ZaragozaEndpoints.busLine("35"),
        "$PORTAL/transporte-urbano/parada-tranvia.json?rows=1",
        // Un poste con servicio casi todo el día (Pº Independencia).
        ZaragozaEndpoints.avanzaArrivals("100"),
        ZaragozaEndpoints.AVANZA_ALERTS,
        "https://api.transitous.org/",
        Photon.reverseUrl(Coordinates.ZARAGOZA_CENTRE),
    )
}
