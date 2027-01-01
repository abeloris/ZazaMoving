package es.zazamoving.ui.map

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import es.zazamoving.core.geocode.Poi
import es.zazamoving.ui.common.argb
import es.zazamoving.ui.common.colorScheme
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Comercios y sitios de OSM, muy discretos: un punto gris pequeño (con zoom
 * de calle) y el nombre en gris claro sólo muy de cerca. Van debajo de las
 * paradas, que son lo importante de la app; se tocan para ver sus datos.
 */
object PoiLayer {
    private const val SOURCE = "pois"
    private const val LAYER_DOT = "pois-dot"
    private const val LAYER_LABEL = "pois-label"
    const val PROP_REF = "ref"
    const val PROP_NAME = "name"
    const val PROP_KEY = "key"
    const val PROP_VALUE = "value"
    const val PROP_ADDRESS = "address"

    val touchable = arrayOf(LAYER_DOT, LAYER_LABEL)

    /** Llamar antes que StopMarkers.install: así queda por debajo de las paradas. */
    fun install(style: Style, context: Context) {
        val scheme = context.colorScheme
        fun color(pick: (ColorScheme) -> Color) = StopMarkers.hex(scheme.argb(pick))
        style.addSource(GeoJsonSource(SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            CircleLayer(LAYER_DOT, SOURCE).withProperties(
                PropertyFactory.circleColor(color(ColorScheme::outline)),
                PropertyFactory.circleOpacity(0.75f),
                PropertyFactory.circleRadius(
                    Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(17, 2.5f), Expression.stop(19, 4.5f)),
                ),
                PropertyFactory.circleStrokeColor(color(ColorScheme::surfaceContainerLowest)),
                PropertyFactory.circleStrokeWidth(1f),
            ).apply { minZoom = 17f },
        )
        style.addLayer(
            SymbolLayer(LAYER_LABEL, SOURCE).withProperties(
                PropertyFactory.textField(Expression.get(PROP_NAME)),
                PropertyFactory.textFont(arrayOf(MapStyleLoader.FONT_BOLD)),
                PropertyFactory.textSize(10.5f),
                PropertyFactory.textColor(color(ColorScheme::onSurfaceVariant)),
                PropertyFactory.textOpacity(0.8f),
                PropertyFactory.textHaloColor(color(ColorScheme::surfaceContainer)),
                PropertyFactory.textHaloWidth(1.2f),
                PropertyFactory.textAnchor("top"),
                PropertyFactory.textOffset(arrayOf(0f, 0.5f)),
                PropertyFactory.textMaxWidth(7f),
                // Los nombres ceden ante calles, paradas y entre sí: sin amontonarse.
                PropertyFactory.textOptional(true),
            ).apply { minZoom = 18f },
        )
    }

    fun render(style: Style, pois: List<Poi>) {
        style.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(
                pois.map { poi ->
                    Feature.fromGeometry(Point.fromLngLat(poi.position.longitude, poi.position.latitude)).apply {
                        addStringProperty(PROP_REF, poi.osmRef)
                        addStringProperty(PROP_NAME, poi.name)
                        addStringProperty(PROP_KEY, poi.key)
                        addStringProperty(PROP_VALUE, poi.value)
                        addStringProperty(PROP_ADDRESS, poi.address)
                    }
                },
            ),
        )
    }
}
