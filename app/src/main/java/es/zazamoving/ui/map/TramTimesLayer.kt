package es.zazamoving.ui.map

import android.content.Context
import androidx.core.content.ContextCompat
import es.zazamoving.R
import es.zazamoving.core.transport.ArrivalEstimate
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.StopArrivals
import es.zazamoving.core.transport.StopKey
import es.zazamoving.core.transport.TransportMode
import kotlin.math.abs
import kotlin.math.cos
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Minutos del próximo tranvía junto a cada andén ("3", ">>" si está en la
 * parada), de cerca. Salen de una sola lectura de todas las paradas.
 */
object TramTimesLayer {
    private const val SOURCE = "tram-times"
    private const val LAYER = "tram-times-label"
    private const val PROP_TEXT = "text"

    /**
     * Junto a las insignias de cada andén (ver StopMarkers): antes sólo hay un
     * punto por parada y no se sabría de qué sentido es la cifra.
     */
    private const val MIN_ZOOM = 15.5f

    private const val PROP_SIDE = "side"
    private const val LEFT = "left"
    private const val RIGHT = "right"

    /**
     * La cifra en verde tranvía con borde, a un lado fijo del icono y fuera del reparto
     * de sitio de MapLibre (si no, salta de lado o parpadea al hacer zoom).
     */
    fun install(style: Style, context: Context, night: Boolean) {
        style.addSource(GeoJsonSource(SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            SymbolLayer(LAYER, SOURCE).withProperties(
                PropertyFactory.textField(Expression.get(PROP_TEXT)),
                PropertyFactory.textSize(13f),
                // La de las cifras (como las Bizi) sólo trae números: ">>" va en la otra.
                PropertyFactory.textFont(
                    Expression.switchCase(
                        Expression.eq(Expression.get(PROP_TEXT), AT_STOP),
                        Expression.literal(arrayOf(MapStyleLoader.FONT_BOLD)),
                        Expression.literal(arrayOf(MapStyleLoader.FONT_FIGURES)),
                    ),
                ),
                PropertyFactory.textColor(StopMarkers.hex(ContextCompat.getColor(context, R.color.mode_tram))),
                PropertyFactory.textHaloColor(if (night) "#FFFFFF" else "#000000"),
                PropertyFactory.textHaloWidth(1.2f),
                // "left" = el texto empieza a la derecha del icono; "right", a su izquierda.
                PropertyFactory.textAnchor(Expression.get(PROP_SIDE)),
                PropertyFactory.textOffset(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(MIN_ZOOM, offset(NEAR_EMS)),
                        Expression.stop(ICON_FULL_ZOOM, offset(FAR_EMS)),
                    ),
                ),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ).also { it.minZoom = MIN_ZOOM }.let(StopMarkers::nearOnly),
        )
    }

    /** La insignia del tranvía deja de crecer en el zoom 17 (ver StopMarkers.badgeLayer). */
    private const val ICON_FULL_ZOOM = 17f

    /** Distancia del centro del icono al texto, en "em" (tamaño de la letra). */
    private const val NEAR_EMS = 1.05f
    private const val FAR_EMS = 1.2f

    private fun offset(ems: Float): Expression = Expression.switchCase(
        Expression.eq(Expression.get(PROP_SIDE), RIGHT),
        Expression.literal(arrayOf(-ems, 0f)),
        Expression.literal(arrayOf(ems, 0f)),
    )

    /**
     * Pone la cifra de cada andén en [shown] (los que se ven en el mapa). Los
     * dos andenes de una parada están a pocos metros: si el otro ([all]) queda
     * a un lado, la cifra va al contrario para no pisarse.
     */
    /** Lo último que se dibujó, y en qué estilo: el estado cambia con cada lectura del GPS, los minutos no. */
    private var rendered: Pair<Style, List<Pair<Stop, String>>>? = null

    fun render(style: Style, shown: List<Stop>, all: List<Stop>, times: Map<StopKey, StopArrivals>) {
        val labels = shown.filter { it.mode == TransportMode.TRAM }.mapNotNull { stop -> times[stop.key]?.let(::label)?.let { stop to it } }
        if (rendered?.first === style && rendered?.second == labels) return
        val source = style.getSourceAs<GeoJsonSource>(SOURCE) ?: return
        rendered = style to labels
        val trams = all.filter { it.mode == TransportMode.TRAM }
        val features = labels.map { (stop, text) ->
            Feature.fromGeometry(Point.fromLngLat(stop.position.longitude, stop.position.latitude)).apply {
                addStringProperty(PROP_TEXT, text)
                addStringProperty(PROP_SIDE, side(stop, trams))
            }
        }
        source.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun side(stop: Stop, trams: List<Stop>): String {
        val sibling = trams.filter { it.key != stop.key && it.name == stop.name }
            .minByOrNull { it.position.distanceTo(stop.position) } ?: return LEFT
        val east = (sibling.position.longitude - stop.position.longitude) * cos(Math.toRadians(stop.position.latitude))
        val north = sibling.position.latitude - stop.position.latitude
        // Andenes uno encima del otro: los dos a la derecha sin pisarse.
        if (abs(east) < abs(north)) return LEFT
        return if (east > 0) RIGHT else LEFT
    }

    private const val AT_STOP = ">>"

    /**
     * Los minutos, como cifra sola (con "~" delante si son de horario); "En la parada" no cabe junto al icono:
     * ">>", como en los paneles del tranvía.
     */
    private fun label(arrivals: StopArrivals): String? {
        val text = when (val next = arrivals.sorted().firstOrNull()?.estimate) {
            ArrivalEstimate.AtStop -> AT_STOP
            is ArrivalEstimate.InMinutes -> if (next.minutes <= 0) AT_STOP else next.minutes.toString()
            else -> null
        } ?: return null
        // Horario de respaldo (Transitous), no tiempo real: "~9".
        return if (arrivals.source.isSchedule) "~$text" else text
    }
}
