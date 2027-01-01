package es.zazamoving.core.transport

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ArrivalAgeTest {

    private val board = StopArrivals(
        StopKey(TransportMode.TRAM, "202"),
        listOf(
            Arrival("L1", "Avenida Academia", ArrivalEstimate.AtStop),
            Arrival("L1", "Avenida Academia", ArrivalEstimate.InMinutes(1)),
            Arrival("L1", "Avenida Academia", ArrivalEstimate.InMinutes(9)),
        ),
        emptyList(),
        ArrivalSource.CITY_API,
        updatedAt = LocalDateTime.parse("2027-01-01T14:51:01"),
    )

    private fun minutesAt(time: String) = ArrivalAge.at(board, LocalDateTime.parse(time)).arrivals.map { it.estimate }

    @Test
    fun `recien calculados no cambian`() {
        assertSame(board, ArrivalAge.at(board, LocalDateTime.parse("2027-01-01T14:51:20")))
    }

    @Test
    fun `pasado medio minuto, un minuto menos`() {
        assertEquals(
            listOf(ArrivalEstimate.AtStop, ArrivalEstimate.InMinutes(0), ArrivalEstimate.InMinutes(8)),
            minutesAt("2027-01-01T14:51:40"),
        )
    }

    @Test
    fun `nunca baja de cero`() {
        assertEquals(
            listOf(ArrivalEstimate.AtStop, ArrivalEstimate.InMinutes(0), ArrivalEstimate.InMinutes(7)),
            minutesAt("2027-01-01T14:53:00"),
        )
    }

    @Test
    fun `con el reloj mal puesto no se toca`() {
        assertSame(board, ArrivalAge.at(board, LocalDateTime.parse("2027-01-01T14:40:00")))
        assertSame(board, ArrivalAge.at(board, LocalDateTime.parse("2027-01-01T15:51:01")))
    }
}
