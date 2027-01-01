package es.zazamoving.core.net

import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceHealthTest {
    private val base = "https://www.zaragoza.es/sede/servicio/urbanismo-infraestructuras"

    @Test
    fun `clasifica cada url por servicio`() {
        assertEquals(Service.PORTAL_BIZI, Service.of("$base/estacion-bicicleta.json?rows=500"))
        assertEquals(Service.PORTAL_BUS_STOPS, Service.of("$base/transporte-urbano/poste-autobus.json?rows=500"))
        assertEquals(Service.PORTAL_BUS_TIMES, Service.of("$base/transporte-urbano/poste-autobus/tuzsa-688.json"))
        assertEquals(Service.PORTAL_TRAM, Service.of("$base/transporte-urbano/parada-tranvia.json?rows=500"))
        assertEquals(Service.PORTAL_BUS_LINES, Service.of("$base/transporte-urbano/linea-autobus/35.json"))
        assertEquals(Service.AVANZA_TIMES, Service.of("https://zaragoza-pasobus.avanzagrupo.com/frm_esquemaparadatime.php?poste=1"))
        assertEquals(Service.BIZI_GBFS, Service.of("https://zaragoza.publicbikesystem.net/customer/gbfs/v2/es/station_status"))
        assertEquals(Service.TRANSITOUS, Service.of("https://api.transitous.org/api/v6/plan?x=1"))
    }

    @Test
    fun `cuenta fallos seguidos y se recupera con un acierto`() {
        var now = 1_000L
        val health = ServiceHealth { now }
        val url = "$base/estacion-bicicleta.json"
        health.record(url, CallResult.Ok(200, 10), 100)
        now += 1000
        health.record(url, CallResult.Empty, 200)
        assertEquals(HealthStatus.DEGRADED, health.snapshot().getValue(Service.PORTAL_BIZI).status)
        health.record(url, CallResult.Empty, 200)
        val stats = health.snapshot().getValue(Service.PORTAL_BIZI)
        assertEquals(HealthStatus.FAILING, stats.status)
        assertEquals(3, stats.calls)
        assertEquals(2, stats.failures)
        assertEquals(1_000L, stats.lastSuccessMillis)
        assertEquals("/sede/servicio/urbanismo-infraestructuras/estacion-bicicleta.json", stats.last!!.endpoint)
        health.record(url, CallResult.Ok(200, 10), 50)
        assertEquals(HealthStatus.OK, health.snapshot().getValue(Service.PORTAL_BIZI).status)
    }

    @Test
    fun `una respuesta ilegible pasa a contar como fallo`() {
        val health = ServiceHealth { 5L }
        val url = "https://api.transitous.org/api/v6/plan"
        health.record(url, CallResult.Ok(200, 3), 10)
        health.markUnreadable(url, "JSON")
        val stats = health.snapshot().getValue(Service.TRANSITOUS)
        assertEquals(1, stats.failures)
        assertEquals(CallResult.Unreadable("JSON"), stats.last!!.result)
    }

    @Test
    fun `un 500 de Avanza es un poste sin tiempos, no un fallo`() {
        val health = ServiceHealth { 1L }
        health.record("https://zaragoza-pasobus.avanzagrupo.com/frm_esquemaparadatime.php?poste=719", CallResult.HttpError(500), 900)
        val stats = health.snapshot().getValue(Service.AVANZA_TIMES)
        assertEquals(HealthStatus.OK, stats.status)
        assertEquals(CallResult.NoData(500), stats.last!!.result)
    }
}

class FeatureSummaryTest {
    private val base = "https://www.zaragoza.es/sede/servicio/urbanismo-infraestructuras"

    @Test
    fun `un respaldo caido no tira la funcion si la fuente principal va`() {
        val health = ServiceHealth { 1L }
        repeat(2) { health.record("$base/estacion-bicicleta.json", CallResult.Empty, 100) }
        health.record("https://zaragoza.publicbikesystem.net/customer/gbfs/v2/es/station_status", CallResult.Ok(200, 9), 100)
        repeat(2) { health.record("$base/transporte-urbano/parada-tranvia.json", CallResult.Empty, 100) }
        val summary = FeatureSummary.of(health.snapshot())
        assertEquals(listOf(Feature.BIZI), summary.working)
        assertEquals(listOf(Feature.TRAM), summary.down)
        assertEquals(false, summary.looksLikeOwnConnection)
    }

    @Test
    fun `si todo falla por red, es la conexion del movil`() {
        val health = ServiceHealth { 1L }
        repeat(2) { health.record("https://zaragoza.publicbikesystem.net/x", CallResult.NetworkError("UnknownHost"), 5) }
        repeat(2) { health.record("https://api.transitous.org/", CallResult.Timeout, 5) }
        assertEquals(true, FeatureSummary.of(health.snapshot()).looksLikeOwnConnection)
    }
}
