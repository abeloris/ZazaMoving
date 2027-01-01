package es.zazamoving.core.navigation

import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.Leg
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.transport.Arrival
import es.zazamoving.core.transport.ArrivalEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardTest {
    private fun p(east: Int) = Coordinates(41.65, -0.90 + east * 0.001)
    private fun place(name: String, east: Int) = LegPlace(name, p(east))

    private fun leg(mode: LegMode, from: Int, to: Int, start: Long, stops: List<LegPlace> = emptyList()) = Leg(
        mode = mode, from = place("x$from", from), to = place("x$to", to), startMillis = start, endMillis = start + 600_000,
        distanceMeters = null, line = if (mode == LegMode.BUS) "35" else null, headsign = null, intermediateStops = stops.size,
        realTime = false, shape = (from..to).map { p(it) }, stops = stops,
    )

    // Andar 0→2, bici 2→10, andar 10→11.
    private val bikeTrip = Journey(listOf(leg(LegMode.WALK, 0, 2, 0), leg(LegMode.BIZI, 2, 10, 600_000), leg(LegMode.WALK, 10, 11, 1_200_000)))

    // Andar 0→2, bus 2→10 (paradas en 4, 6, 8), andar 10→11.
    private val busTrip = Journey(
        listOf(
            leg(LegMode.WALK, 0, 2, 0),
            leg(LegMode.BUS, 2, 10, 600_000, listOf(place("P4", 4), place("P6", 6), place("P8", 8))),
            leg(LegMode.WALK, 10, 11, 1_200_000),
        ),
    )

    @Test
    fun `tarifas 2026 con abono anual o mensual`() {
        val pass = BiziPass.YEAR_OR_MONTH
        assertEquals(0, BiziFare.costCents(pass, 29 * 60_000L))
        assertEquals(0, BiziFare.costCents(pass, 30 * 60_000L))
        assertEquals(50, BiziFare.costCents(pass, 30 * 60_000L + 1))
        assertEquals(50, BiziFare.costCents(pass, 60 * 60_000L))
        assertEquals(550, BiziFare.costCents(pass, 61 * 60_000L))
        assertEquals(1050, BiziFare.costCents(pass, 91 * 60_000L))
    }

    @Test
    fun `tarifas de abono de dia y viaje suelto`() {
        assertEquals(50, BiziFare.costCents(BiziPass.DAY, 10 * 60_000L))
        assertEquals(100, BiziFare.costCents(BiziPass.DAY, 45 * 60_000L))
        assertEquals(100, BiziFare.costCents(BiziPass.SINGLE, 10 * 60_000L))
        assertEquals(200, BiziFare.costCents(BiziPass.SINGLE, 45 * 60_000L))
        assertEquals(700, BiziFare.costCents(BiziPass.SINGLE, 70 * 60_000L))
    }

    @Test
    fun `avisa antes y al acabar la media hora gratis y la hora`() {
        val warnings = BiziFare.warnings(BiziPass.YEAR_OR_MONTH, 90)
        assertEquals(listOf(25, 30, 55, 60, 85, 90), warnings.map { it.atMinutes })
        assertTrue(warnings[0].soon && warnings[0].endsFree)
        assertEquals(50, warnings[1].totalCents)
        assertEquals(550, warnings[3].totalCents)
    }

    @Test
    fun `cada aviso se da una sola vez y no se repiten los viejos`() {
        val pass = BiziPass.YEAR_OR_MONTH
        assertNull(BiziFare.due(pass, 20 * 60_000L, -1))
        val first = BiziFare.due(pass, 25 * 60_000L + 5_000, -1)!!
        assertEquals(25, first.atMinutes)
        assertNull(BiziFare.due(pass, 26 * 60_000L, first.atMinutes))
        // Volviendo tras un rato sin la app: sólo el último que toca.
        assertEquals(30, BiziFare.due(pass, 31 * 60_000L, -1)!!.atMinutes)
    }

    @Test
    fun `formato de euros`() {
        assertEquals("0,50 €", BiziFare.format(50))
        assertEquals("5 €", BiziFare.format(500))
        assertEquals("10,50 €", BiziFare.format(1050))
    }

    @Test
    fun `el boton sale llegando a la estacion y en el tramo en bici`() {
        val walkingFar = NavProgress(0, NavPhase.WALKING, metersToLegEnd = 600.0, located = true)
        assertNull(Boarding.target(bikeTrip, walkingFar, null))
        val walkingNear = walkingFar.copy(metersToLegEnd = 100.0)
        assertEquals(1, Boarding.target(bikeTrip, walkingNear, null))
        val unlocking = NavProgress(1, NavPhase.UNLOCKING, metersToLegEnd = 600.0, located = true)
        assertEquals(1, Boarding.target(bikeTrip, unlocking, null))
        // Ya confirmado, no hay botón de subir.
        assertNull(Boarding.target(bikeTrip, unlocking, Onboard(1, LegMode.BIZI, 0)))
    }

    @Test
    fun `con la bici cogida no vuelve a cogiendo la bici`() {
        val onboard = Onboard(1, LegMode.BIZI, 0)
        // Aún junto a la estación de salida (el GPS diría "cogiendo la bici").
        val progress = NavigationTracker.progress(bikeTrip, p(2), 0, null, onboard)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.CYCLING, progress.phase)
    }

    @Test
    fun `estoy en el bus salta al tramo del bus y cuenta paradas`() {
        val walking = NavigationTracker.progress(busTrip, p(1), 0, null)
        assertEquals(0, walking.legIndex)
        val onboard = Onboard(1, LegMode.BUS, 0)
        val riding = NavigationTracker.progress(busTrip, p(2), 0, walking, onboard)
        assertEquals(1, riding.legIndex)
        assertEquals(NavPhase.RIDING, riding.phase)
        assertEquals(4, riding.stopsLeft)
    }

    @Test
    fun `la hora de bajada sale de cuando se subio, no del horario`() {
        val leg = busTrip.legs[1] // 10 min previstos
        // Se cogió un bus 7 min más tarde que el previsto; sin posición.
        val boardedAt = leg.startMillis + 7 * 60_000
        val onboard = Onboard(1, LegMode.BUS, boardedAt)
        val progress = NavProgress(1, NavPhase.RIDING, metersToLegEnd = null)
        assertEquals(boardedAt + leg.durationMillis, NavigationTracker.legEndEta(leg, progress, onboard, boardedAt + 60_000))
        // Con posición, por lo que queda del trazado (la mitad → la mitad del tiempo).
        val now = boardedAt + 120_000
        val half = NavigationTracker.lengthOf(leg) / 2
        val located = NavProgress(1, NavPhase.RIDING, metersToLegEnd = half, located = true)
        assertEquals(now + leg.durationMillis / 2, NavigationTracker.legEndEta(leg, located, onboard, now))
        // Sin confirmar, el horario.
        assertEquals(leg.endMillis, NavigationTracker.legEndEta(leg, progress, null, 0))
    }

    @Test
    fun `proximos de la linea en el sentido del viaje`() {
        val arrivals = listOf(
            Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(4)),
            Arrival("35", "Villanueva de Gállego", ArrivalEstimate.InMinutes(2)),
            Arrival("35", "Parque Goya", ArrivalEstimate.InMinutes(16)),
            Arrival("38", "Parque Goya", ArrivalEstimate.AtStop),
        )
        assertEquals(listOf(4, 16), Departures.forLine(arrivals, "35", "Parque Goya"))
        // Sin sentido reconocible, todos los de la línea.
        assertEquals(listOf(2, 4, 16), Departures.forLine(arrivals, "35", null))
        assertEquals("1", Departures.normalizeLine("L1"))
        assertEquals(listOf(0), Departures.forLine(listOf(Arrival("L1", "Mago de Oz", ArrivalEstimate.AtStop)), "L1", "Avenida Academia"))
    }

    @Test
    fun `guarda y recupera el vehiculo`() {
        val onboard = Onboard(2, LegMode.TRAM, 1234L)
        assertEquals(onboard, Onboard.decode(onboard.encode()))
        assertNull(Onboard.decode("roto"))
    }

    @Test
    fun `viaje en bici completo con el boton pulsado llegando a la estacion`() {
        // Andando, a 1 punto (~84 m) de la estación: sale el botón para el tramo en bici.
        var progress = NavigationTracker.progress(bikeTrip, p(1), 0, null)
        assertEquals(0, progress.legIndex)
        assertEquals(1, Boarding.target(bikeTrip, progress, null))
        val onboard = Onboard(1, LegMode.BIZI, 0)
        // Pulsado antes de llegar del todo: pasa al tramo en bici, ya pedaleando.
        progress = NavigationTracker.progress(bikeTrip, p(1), 0, progress, onboard)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.CYCLING, progress.phase)
        assertNull(Boarding.target(bikeTrip, progress, onboard))
        // Por el camino sigue en bici; un salto del GPS hacia atrás no lo devuelve a andar.
        progress = NavigationTracker.progress(bikeTrip, p(6), 0, progress, onboard)
        assertEquals(NavPhase.CYCLING, progress.phase)
        progress = NavigationTracker.progress(bikeTrip, p(1), 0, progress, onboard)
        assertEquals(1, progress.legIndex)
        // En la estación de llegada pasa al tramo a pie (el controlador para ahí el cronómetro).
        progress = NavigationTracker.progress(bikeTrip, p(10), 0, progress, onboard)
        assertEquals(2, progress.legIndex)
        assertEquals(NavPhase.WALKING, progress.phase)
    }

    @Test
    fun `viaje en bus completo sin gps sigue en el bus por la hora`() {
        val onboard = Onboard(1, LegMode.BUS, 500_000)
        var progress = NavigationTracker.progress(busTrip, null, 500_000, null, onboard)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.RIDING, progress.phase)
        // Pasada la hora prevista de bajada, con margen por si va con retraso, sigue dentro.
        progress = NavigationTracker.progress(busTrip, null, 1_300_000, progress, onboard)
        assertEquals(1, progress.legIndex)
        assertEquals(NavPhase.RIDING, progress.phase)
    }

    @Test
    fun `en el bus confirmado cuenta paradas y baja al llegar`() {
        val onboard = Onboard(1, LegMode.BUS, 0)
        var progress = NavigationTracker.progress(busTrip, p(2), 0, null, onboard)
        assertEquals(NavPhase.RIDING, progress.phase)
        progress = NavigationTracker.progress(busTrip, p(7), 0, progress, onboard)
        assertEquals(listOf("P8", "x10"), progress.upcomingStops.map { it.name })
        progress = NavigationTracker.progress(busTrip, p(9), 0, progress, onboard)
        assertEquals(1, progress.stopsLeft) // aquí salta el aviso "Bajas en la próxima"
        progress = NavigationTracker.progress(busTrip, p(10), 0, progress, onboard)
        assertEquals(2, progress.legIndex)
    }

    @Test
    fun `el boton no sale lejos ni despues de llegar`() {
        assertNull(Boarding.target(busTrip, NavProgress(0, NavPhase.WALKING, 300.0, located = true), null))
        assertEquals(1, Boarding.target(busTrip, NavProgress(0, NavPhase.WALKING, 200.0, located = true), null))
        // Sin GPS no se sabe la distancia: sale.
        assertEquals(1, Boarding.target(busTrip, NavProgress(0, NavPhase.WALKING, null), null))
        // En el último tramo a pie no hay vehículo después.
        assertNull(Boarding.target(busTrip, NavProgress(2, NavPhase.WALKING, 50.0, located = true), null))
        assertNull(Boarding.target(busTrip, NavProgress(2, NavPhase.ARRIVED, 0.0, located = true), null))
    }
}
