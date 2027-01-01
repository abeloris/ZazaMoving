package es.zazamoving.core.bike

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.streets.StreetGraph
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Con la red de verdad (assets/streets/graph.bin): que carga, que encuentra rutas y en cuánto tiempo. */
class BikeRouterRealDataTest {
    private val file = File("../../app/src/main/assets/streets/graph.bin")

    @Test
    fun `rutas reales por zaragoza`() {
        assumeTrue(file.exists())
        var t = System.nanoTime()
        val graph = StreetGraph.read(file.readBytes())
        val load = (System.nanoTime() - t) / 1_000_000
        val router = BikeRouter(graph)
        val pairs = mapOf(
            "SanFrancisco-PuertoVenecia" to (Coordinates(41.64101, -0.894409) to Coordinates(41.608748, -0.890186)),
            "Pilar-Delicias" to (Coordinates(41.6564, -0.8784) to Coordinates(41.6589, -0.9113)),
            "Romareda-PzaAragon" to (Coordinates(41.6365, -0.9010) to Coordinates(41.6478, -0.8848)),
            "Torrero-Pilar" to (Coordinates(41.6270, -0.8870) to Coordinates(41.6564, -0.8784)),
            "PzaEspana-Actur" to (Coordinates(41.6516, -0.8786) to Coordinates(41.6745, -0.8880)),
        )
        val out = StringBuilder()
        println("carga ${load} ms, ${graph.nodeCount} nodos, ${graph.edgeCount} tramos")
        for ((name, pair) in pairs) {
            t = System.nanoTime()
            val route = router.route(pair.first, pair.second)
            val ms = (System.nanoTime() - t) / 1_000_000
            assertNotNull(name, route)
            println("$name: %.2f km, %.1f min, %d ms".format(route!!.meters / 1000, route.seconds / 60, ms))
            assertTrue(ms < 3000)
            out.append(name).append('\t').append(route.shape.joinToString(";") { "${it.latitude},${it.longitude}" }).append('\n')
        }
        System.getenv("BIKE_ROUTES_OUT")?.let { File(it).writeText(out.toString()) }
    }
}

class WalkRouterRealDataTest {
    private val file = File("../../app/src/main/assets/streets/graph.bin")

    @Test
    fun `a pie por las calles, no en linea recta`() {
        assumeTrue(file.exists())
        val graph = StreetGraph.read(file.readBytes())
        val walk = es.zazamoving.core.streets.WalkRouter(graph)
        // Plaza de España → plaza del Pilar (por la calle Alfonso o Don Jaime)
        val from = Coordinates(41.6516, -0.8786)
        val to = Coordinates(41.6564, -0.8784)
        val route = walk.route(from, to, 1.3)!!
        println("walk: %.0f m, %.1f min, %d puntos".format(route.meters, route.seconds / 60, route.shape.size))
        assertTrue(route.shape.size > 4)
        assertTrue(route.meters > from.distanceTo(to) && route.meters < from.distanceTo(to) * 1.6)
    }
}
