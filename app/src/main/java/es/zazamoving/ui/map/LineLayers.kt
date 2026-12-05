package es.zazamoving.ui.map

import es.zazamoving.core.bus.LineRoute
import es.zazamoving.core.geo.Coordinates
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * El recorrido de una línea de bus: sus trazados en el color oficial de la
 * línea, con borde, y un punto en cada poste. Va por debajo de las paradas,
 * que se siguen pudiendo tocar para ver sus tiempos.
 */
object LineLayers {
    private const val SOURCE_SHAPES = "line-shapes"
    private const val SOURCE_STOPS = "line-stops"
    private const val LAYER_CASING = "line-casing"
    private const val LAYER_SHAPE = "line-shape"
    private const val LAYER_STOPS = "line-stops"

    fun install(style: Style, night: Boolean) {
        style.addSource(GeoJsonSource(SOURCE_SHAPES, empty()))
        style.addSource(GeoJsonSource(SOURCE_STOPS, empty()))
        val below = StopMarkers.LOWEST_STOP_LAYER
        style.addLayerBelow(
            LineLayer(LAYER_CASING, SOURCE_SHAPES).withProperties(
                PropertyFactory.lineColor(if (night) "#000000" else "#FFFFFF"),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
            below,
        )
        style.addLayerBelow(
            LineLayer(LAYER_SHAPE, SOURCE_SHAPES).withProperties(
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
            below,
        )
        style.addLayerBelow(
            CircleLayer(LAYER_STOPS, SOURCE_STOPS).withProperties(
                PropertyFactory.circleRadius(4f),
                PropertyFactory.circleColor(if (night) "#1F1F1F" else "#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.5f),
            ).also { it.minZoom = 12f },
            below,
        )
    }

    /** Dibuja [route] (o nada) con [color] (`#RRGGBB`); [stops], las posiciones de sus postes. */
    fun render(style: Style, route: LineRoute?, stops: List<Coordinates>, color: String) {
        val shapes = style.getSourceAs<GeoJsonSource>(SOURCE_SHAPES) ?: return
        val points = style.getSourceAs<GeoJsonSource>(SOURCE_STOPS) ?: return
        style.getLayerAs<LineLayer>(LAYER_SHAPE)?.setProperties(PropertyFactory.lineColor(color))
        style.getLayerAs<CircleLayer>(LAYER_STOPS)?.setProperties(PropertyFactory.circleStrokeColor(color))
        if (route == null) {
            shapes.setGeoJson(empty())
            points.setGeoJson(empty())
            return
        }
        shapes.setGeoJson(
            FeatureCollection.fromFeatures(
                route.shapes.map { shape ->
                    Feature.fromGeometry(LineString.fromLngLats(shape.map { Point.fromLngLat(it.longitude, it.latitude) }))
                },
            ),
        )
        points.setGeoJson(
            FeatureCollection.fromFeatures(stops.map { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }),
        )
    }

    private fun empty() = FeatureCollection.fromFeatures(emptyList<Feature>())
}
