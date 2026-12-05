package es.zazamoving.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TramStop
import es.zazamoving.core.transport.TransportMode

/**
 * Una fila por parada de cualquier modo. Una sola tabla basta: los campos
 * propios de cada modo son pocos y anulables.
 */
@Entity(tableName = "stops", indices = [Index("mode")])
data class StopEntity(
    @PrimaryKey val key: String,
    val mode: String,
    val apiId: String,
    val number: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** Líneas separadas por comas. */
    val lines: String,
    val bikesAvailable: Int?,
    val docksAvailable: Int?,
    val inService: Boolean?,
    val lastUpdated: String?,
) {
    fun toStop(): Stop? {
        val mode = TransportMode.entries.firstOrNull { it.name == this.mode } ?: return null
        val key = StopKey(mode, apiId)
        val position = Coordinates(latitude, longitude)
        val lineList = lines.split(',').filter { it.isNotBlank() }
        return when (mode) {
            TransportMode.BIZI -> BiziStation(
                key = key,
                number = number,
                name = name,
                position = position,
                bikesAvailable = bikesAvailable ?: 0,
                docksAvailable = docksAvailable ?: 0,
                inService = inService ?: true,
                lastUpdated = lastUpdated,
            )
            TransportMode.BUS -> BusStop(key, number ?: apiId, name, position, lineList)
            TransportMode.TRAM -> TramStop(key, name, position, lineList)
        }
    }

    companion object {
        fun from(stop: Stop): StopEntity {
            val bizi = stop as? BiziStation
            return StopEntity(
                key = stop.key.encode(),
                mode = stop.mode.name,
                apiId = stop.key.apiId,
                number = when (stop) {
                    is BiziStation -> stop.number
                    is BusStop -> stop.number
                    is TramStop -> null
                },
                name = stop.name,
                latitude = stop.position.latitude,
                longitude = stop.position.longitude,
                lines = stop.lines.joinToString(","),
                bikesAvailable = bizi?.bikesAvailable,
                docksAvailable = bizi?.docksAvailable,
                inService = bizi?.inService,
                lastUpdated = bizi?.lastUpdated,
            )
        }
    }
}
