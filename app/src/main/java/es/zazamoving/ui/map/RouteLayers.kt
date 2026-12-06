package es.zazamoving.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.content.ContextCompat
import es.zazamoving.core.journey.Journey
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.journey.LegPlace
import es.zazamoving.core.navigation.NavPhase
import es.zazamoving.core.navigation.NavProgress
import com.google.android.material.color.MaterialColors
import es.zazamoving.ui.journey.JourneyViews
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * La ruta elegida: los tramos a pie punteados en gris, los demás continuos con
 * el color de su modo, y un punto en cada estación o parada donde se sube o baja.
 *
 * En bus y tranvía también se ven las paradas intermedias (un puntito sobre la
 * línea) y los nombres: los de subida y bajada desde lejos, los demás de
 * cerca. Navegando, las ya pasadas se apagan y la próxima se marca más grande,
 * para no perderse.
 */
object RouteLayers {
    private const val SOURCE_LINES = "route-lines"
    private const val SOURCE_POINTS = "route-points"
    private const val PROP_COLOR = "color"
    private const val PROP_WALK = "walk"
    private const val SOURCE_STOPS = "route-stops"
    private const val PROP_NAME = "name"
    private const val PROP_KIND = "kind"
    private const val KIND_END = "end"
    private const val KIND_MID = "mid"
    private const val KIND_NEXT = "next"
    private const val PROP_PASSED = "passed"

    fun install(style: Style, context: Context, night: Boolean) {
        style.addSource(GeoJsonSource(SOURCE_LINES, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addSource(GeoJsonSource(SOURCE_POINTS, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addSource(GeoJsonSource(SOURCE_STOPS, FeatureCollection.fromFeatures(emptyList<Feature>())))
        val casing = if (night) "#000000" else "#FFFFFF"
        val below = StopMarkers.LOWEST_STOP_LAYER
        style.addLayerBelow(
            LineLayer("route-casing", SOURCE_LINES)
                .withFilter(Expression.eq(Expression.get(PROP_WALK), false))
                .withProperties(
                    PropertyFactory.lineColor(casing),
                    PropertyFactory.lineWidth(9f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            below,
        )
        style.addLayerBelow(
            LineLayer("route-ride", SOURCE_LINES)
                .withFilter(Expression.eq(Expression.get(PROP_WALK), false))
                .withProperties(
                    PropertyFactory.lineColor(Expression.toColor(Expression.get(PROP_COLOR))),
                    PropertyFactory.lineWidth(5.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            below,
        )
        // Andando: puntos redondos azules (el azul de tu ubicación) con aro blanco,
        // colocados a lo largo de la línea. No se confunden con los caminos del
        // mapa, que son una línea gris de puntitos.
        style.addImage(WALK_DOT, walkDot(context, night))
        style.addLayerBelow(
            SymbolLayer("route-walk", SOURCE_LINES)
                .withFilter(Expression.eq(Expression.get(PROP_WALK), true))
                .withProperties(
                    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                    PropertyFactory.symbolSpacing(
                        Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(12, 7f), Expression.stop(17, 13f)),
                    ),
                    PropertyFactory.iconImage(WALK_DOT),
                    PropertyFactory.iconSize(
                        Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(12, 0.6f), Expression.stop(17, 1f)),
                    ),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                ),
            below,
        )
        // Un aro bajo cada estación o parada de la ruta, no encima: el número de
        // bicis o anclajes libres de la estación tiene que seguir leyéndose.
        style.addLayerBelow(
            CircleLayer("route-points", SOURCE_POINTS).withProperties(
                PropertyFactory.circleRadius(
                    Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11, 6.5f), Expression.stop(16, 16.5f)),
                ),
                PropertyFactory.circleColor(if (night) "#1F1F1F" else "#FFFFFF"),
                PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get(PROP_COLOR))),
                PropertyFactory.circleStrokeWidth(3f),
            ),
            below,
        )
        installStops(style, context, night)
    }

    /** Paradas intermedias y nombres de las paradas de la ruta (ver la cabecera). */
    private fun installStops(style: Style, context: Context, night: Boolean) {
        val surface = if (night) "#1F1F1F" else "#FFFFFF"
        val passed = StopMarkers.hex(MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutline, 0))
        val modeColor = Expression.toColor(Expression.get(PROP_COLOR))
        val isPassed = Expression.eq(Expression.get(PROP_PASSED), true)
        val isNext = Expression.eq(Expression.get(PROP_KIND), KIND_NEXT)
        // Encima de las paradas del mapa: si no, los cuadraditos de bus taparían las de la ruta.
        style.addLayer(
            CircleLayer("route-stops", SOURCE_STOPS)
                .withFilter(Expression.neq(Expression.get(PROP_KIND), KIND_END))
                .withProperties(
                    PropertyFactory.circleRadius(
                        Expression.interpolate(
                            Expression.linear(), Expression.zoom(),
                            Expression.stop(12, Expression.switchCase(isNext, Expression.literal(4.5f), Expression.literal(2.2f))),
                            Expression.stop(16, Expression.switchCase(isNext, Expression.literal(9f), Expression.literal(4.8f))),
                        ),
                    ),
                    PropertyFactory.circleColor(Expression.switchCase(isNext, modeColor, Expression.toColor(Expression.literal(surface)))),
                    PropertyFactory.circleStrokeColor(Expression.switchCase(isPassed, Expression.toColor(Expression.literal(passed)), isNext, Expression.toColor(Expression.literal(surface)), modeColor)),
                    PropertyFactory.circleStrokeWidth(Expression.switchCase(isNext, Expression.literal(3f), Expression.literal(2f))),
                    PropertyFactory.circleOpacity(Expression.switchCase(isPassed, Expression.literal(0.6f), Expression.literal(1f))),
                    PropertyFactory.circleStrokeOpacity(Expression.switchCase(isPassed, Expression.literal(0.6f), Expression.literal(1f))),
                ),
        )
        val halo = if (night) "#000000" else "#FFFFFF"
        fun names(id: String, filter: Expression, minZoom: Float, size: Float) = SymbolLayer(id, SOURCE_STOPS)
            .withFilter(filter)
            .withProperties(
                PropertyFactory.textField(Expression.get(PROP_NAME)),
                PropertyFactory.textFont(arrayOf(MapStyleLoader.FONT_BOLD)),
                PropertyFactory.textSize(size),
                PropertyFactory.textColor(Expression.switchCase(isPassed, Expression.toColor(Expression.literal(passed)), modeColor)),
                PropertyFactory.textHaloColor(halo),
                PropertyFactory.textHaloWidth(1.8f),
                PropertyFactory.textMaxWidth(8f),
                // Al lado que quede libre: no tapa la línea de la ruta ni otros nombres.
                PropertyFactory.textVariableAnchor(arrayOf("left", "right", "top", "bottom")),
                PropertyFactory.textRadialOffset(1.3f),
                PropertyFactory.textJustify("auto"),
            ).also { it.minZoom = minZoom }
        // Los nombres, por encima de las paradas del mapa: son las que importan en la ruta.
        style.addLayer(names("route-stop-names", Expression.eq(Expression.get(PROP_KIND), KIND_MID), 15f, 11f))
        style.addLayer(names("route-end-names", Expression.neq(Expression.get(PROP_KIND), KIND_MID), 12.5f, 12.5f))
    }

    /** Dibuja [journey]; con [progress] (navegando), apaga lo ya recorrido y marca la próxima parada. */
    fun render(style: Style, context: Context, journey: Journey?, progress: NavProgress? = null) {
        val lines = style.getSourceAs<GeoJsonSource>(SOURCE_LINES) ?: return
        val points = style.getSourceAs<GeoJsonSource>(SOURCE_POINTS) ?: return
        val stops = style.getSourceAs<GeoJsonSource>(SOURCE_STOPS) ?: return
        if (journey == null) {
            lines.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            points.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            stops.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            return
        }
        stops.setGeoJson(FeatureCollection.fromFeatures(stopFeatures(context, journey, progress)))
        val lineFeatures = journey.legs.mapNotNull { leg ->
            val shape = leg.shape.ifEmpty { listOf(leg.from.position, leg.to.position) }
            if (shape.size < 2) return@mapNotNull null
            Feature.fromGeometry(LineString.fromLngLats(shape.map { Point.fromLngLat(it.longitude, it.latitude) })).apply {
                addStringProperty(PROP_COLOR, color(context, leg.mode))
                addBooleanProperty(PROP_WALK, leg.mode == LegMode.WALK)
            }
        }
        // Un punto en cada extremo de tramo que no sea andar: estaciones Bizi y paradas.
        val pointFeatures = journey.legs.filter { it.mode != LegMode.WALK }.flatMap { leg ->
            listOf(leg.from.position, leg.to.position).map { position ->
                Feature.fromGeometry(Point.fromLngLat(position.longitude, position.latitude)).apply {
                    addStringProperty(PROP_COLOR, color(context, leg.mode))
                }
            }
        }
        lines.setGeoJson(FeatureCollection.fromFeatures(lineFeatures))
        points.setGeoJson(FeatureCollection.fromFeatures(pointFeatures))
    }

    /**
     * Las paradas de cada tramo de bus o tranvía: subida y bajada ("end"), las
     * de en medio ("mid") y, navegando, la próxima ("next"). Las de tramos ya
     * hechos y las ya pasadas del tramo actual van marcadas como pasadas.
     */
    private fun stopFeatures(context: Context, journey: Journey, progress: NavProgress?): List<Feature> {
        val features = ArrayList<Feature>()
        journey.legs.forEachIndexed { index, leg ->
            if (leg.mode != LegMode.BUS && leg.mode != LegMode.TRAM) return@forEachIndexed
            val color = color(context, leg.mode)
            val current = progress?.legIndex == index
            val ahead = if (current) progress!!.upcomingStops else emptyList()
            val riding = current && progress!!.phase == NavPhase.RIDING
            fun isAhead(place: LegPlace) = ahead.any { it.name == place.name && it.position.distanceTo(place.position) < 60.0 }
            fun passed(place: LegPlace): Boolean =
                progress != null && (index < progress.legIndex || riding && !isAhead(place))
            fun add(place: LegPlace, kind: String, isPassed: Boolean) {
                features += Feature.fromGeometry(Point.fromLngLat(place.position.longitude, place.position.latitude)).apply {
                    addStringProperty(PROP_COLOR, color)
                    addStringProperty(PROP_NAME, place.name)
                    addStringProperty(PROP_KIND, kind)
                    addBooleanProperty(PROP_PASSED, isPassed)
                }
            }
            val next = if (riding) ahead.firstOrNull() else null
            add(leg.from, KIND_END, passed(leg.from))
            leg.stops.forEach { stop ->
                val isNext = next != null && next.name == stop.name && next.position.distanceTo(stop.position) < 60.0
                add(stop, if (isNext) KIND_NEXT else KIND_MID, passed(stop))
            }
            add(leg.to, KIND_END, passed(leg.to))
        }
        return features
    }

    private const val WALK_DOT = "route-walk-dot"

    /** Un punto del tramo a pie: azul, con aro blanco (negro de noche) y una sombra muy suave. */
    private fun walkDot(context: Context, night: Boolean): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (12 * density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        canvas.drawCircle(c, c, 4.6f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) 0xFF1F1F1F.toInt() else 0xFFFFFFFF.toInt()
            setShadowLayer(1.2f * density, 0f, 0.5f * density, 0x40000000)
        })
        canvas.drawCircle(c, c, 3.2f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = StopMarkers.USER_COLOR })
        return bitmap
    }

    private fun color(context: Context, mode: LegMode) = StopMarkers.hex(ContextCompat.getColor(context, JourneyViews.color(mode)))
}
