package es.zazamoving.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.journey.LegMode
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.transport.AvailabilityLevel
import es.zazamoving.core.transport.BiziAvailability
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.Stop
import es.zazamoving.core.transport.TransportMode
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.journey.JourneyViews
import es.zazamoving.ui.places.PlaceIcon
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Las paradas en el mapa, una fuente por modo. Así el refresco de las Bizi,
 * cada minuto, sólo reescribe sus ~130 estaciones y no los 1 270 postes de
 * bus, que cambian una vez al día.
 *
 * Como en Google Maps o CoMaps, pesan poco a media distancia y se convierten
 * en insignias de cerca:
 * - bus: cuadradito rojo sin icono; de cerca, cuadrado redondeado con el bus;
 * - tranvía: punto verde; de cerca, insignia redonda con el tranvía y el nombre;
 * - Bizi: punto del color de lo que queda; de cerca, insignia con el número.
 * Las formas distintas (cuadrado / redondo) se leen sin depender del color.
 *
 * Para que no se amontonen, cada parada lleva su "tier": desde qué zoom sale
 * como punto (ver [tiers]). Se calcula aquí, una vez, en vez de con las
 * colisiones de MapLibre: así no parpadean ni tapan los nombres del mapa.
 * Con "llevo una Bizi" el color y el número cuentan anclajes libres.
 */
object StopMarkers {
    const val PROP_KEY = "key"
    private const val PROP_COLOR = "color"
    private const val PROP_LABEL = "label"
    private const val PROP_NAME = "name"

    const val USER_SOURCE_ID = "user-position"
    const val PLACES_SOURCE_ID = "saved-places"
    const val PICKED_SOURCE_ID = "picked-place"

    private const val PROP_TIER = "tier"
    private const val PROP_LEVEL = "level"

    private const val LAYER_BUS = "stops-bus"
    private const val LAYER_BUS_MORE = "stops-bus-more"
    private const val LAYER_TRAM = "stops-tram"
    private const val LAYER_TRAM_NAME = "stops-tram-name"
    private const val LAYER_BIZI = "stops-bizi"
    private const val LAYER_BIZI_BADGE = "stops-bizi-badge"
    private const val LAYER_BIZI_LABEL = "stops-bizi-label"
    private const val LAYER_BUS_ICON = "stops-bus-icon"
    private const val LAYER_TRAM_ICON = "stops-tram-icon"
    private const val LAYER_BIZI_ICON = "stops-bizi-icon"

    /** Desde aquí, todas las paradas de bus y tranvía como insignias (sin apartar ninguna). */
    private const val BADGE_ZOOM = 15.5f
    /** Postes que a 13.5 se pisarían con otro: salen a partir de aquí. */
    private const val BUS_MORE_ZOOM = 14.5f

    /** Separación mínima entre puntos de bus (en metros) para cada tier; ver [tiers]. */
    private const val BUS_SPACING_FAR_M = 60.0
    private const val BUS_SPACING_NEAR_M = 30.0
    private const val TIER_FIRST = 0
    private const val TIER_MORE = 1
    private const val TIER_BADGE_ONLY = 2

    /** Tamaño del dibujo de los iconos; MapLibre lo escala con el zoom. */
    private const val ICON_DP = 16f

    /** El número de bicis aparece a partir de aquí; antes, el icono de bici. */
    /**
     * Qué se ve según lo lejos que esté el mapa, para no llenarlo de puntos:
     * de lejos sólo el tranvía (pocas paradas, la columna de la ciudad); al
     * acercarse, las Bizi; a nivel de barrio, los postes de bus; de cerca, los
     * iconos y los números de bicis.
     */
    private const val BIZI_MIN_ZOOM = 12.5f
    private const val BUS_MIN_ZOOM = 13.5f
    private const val BIZI_ICON_ZOOM = 14f
    private const val BIZI_LABEL_ZOOM = 15f
    private const val LAYER_USER = "user-position"
    private const val LAYER_USER_HEADING = "user-heading"
    private const val PROP_BEARING = "bearing"
    private const val PROP_PUCK = "puck"
    private const val PUCK_WALK = "walk"
    /** El azul de tu ubicación (y de los tramos a pie de la ruta). */
    const val USER_COLOR = 0xFF1A73E8.toInt()
    private const val HEADING_DP = 44f
    private const val LAYER_PLACES = "saved-places"
    private const val LAYER_PLACES_LABEL = "saved-places-label"
    private const val LAYER_PLACES_ICON = "saved-places-icon"

    /** El icono dentro del punto, desde aquí (antes el punto es pequeño); el nombre, desde aquí. */
    private const val PLACE_ICON_ZOOM = 14.5f
    private const val PLACE_LABEL_ZOOM = 12.5f
    private const val PROP_ICON = "icon"
    private const val PLACE_RADIUS_DP = 10.5f
    private const val ICON_LIGHT = 0xFFFFFFFF.toInt()
    private const val LAYER_PICKED = "picked-place"
    private const val PICKED_PIN = "picked-pin"

    /** Silueta de "location_on" (Material Symbols, Apache 2.0), sin el agujero. */
    private const val PIN_PATH = "M12,22q-4.025,-3.425 -6.012,-6.363Q4,12.7 4,10.2q0,-3.75 2.413,-5.975Q8.825,2 12,2t5.587,2.225Q20,6.45 20,10.2q0,2.5 -1.987,5.437Q16.025,18.575 12,22Z"

    /** La capa más baja de las paradas: la ruta se dibuja justo debajo. */
    const val LOWEST_STOP_LAYER = LAYER_BUS

    val touchableLayers = arrayOf(
        LAYER_BIZI_BADGE, LAYER_BIZI, LAYER_TRAM_ICON, LAYER_TRAM, LAYER_BUS_ICON, LAYER_BUS, LAYER_BUS_MORE,
    )

    /** Las ubicaciones guardadas también se tocan: abren su tarjeta con "Cómo llegar". */
    val placeLayers = arrayOf(LAYER_PLACES_ICON, LAYER_PLACES)
    const val PROP_PLACE_ID = "place_id"

    fun sourceId(mode: TransportMode) = "stops-${mode.name.lowercase()}"

    fun install(style: Style, context: Context, night: Boolean) {
        // Los iconos se pasan ya coloreados (en blanco, que se lee sobre el color de
        // cada modo): MapLibre sólo sabe teñir imágenes SDF, y un vectorial no lo es.
        TransportMode.entries.forEach { mode -> style.addImage(iconId(mode), iconBitmap(context, ModeStyle.icon(mode), ICON_LIGHT)) }
        val bus = ContextCompat.getColor(context, R.color.mode_bus)
        val tram = ContextCompat.getColor(context, R.color.mode_tram)
        style.addImage(BADGE_BUS, badge(context, bus, R.drawable.ic_bus, square = true, sizeDp = BADGE_BUS_DP))
        style.addImage(BADGE_BUS_SMALL, badge(context, bus, null, square = true, sizeDp = BADGE_BUS_SMALL_DP))
        style.addImage(BADGE_TRAM, badge(context, tram, R.drawable.ic_tram, square = false, sizeDp = BADGE_TRAM_DP))
        AvailabilityLevel.entries.forEach { level ->
            val color = ContextCompat.getColor(context, ModeStyle.availability(level))
            style.addImage(biziBadgeId(level), badge(context, color, null, square = false, sizeDp = BADGE_BIZI_DP))
        }
        val onPlace = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, ICON_LIGHT)
        PlaceIcon.entries.forEach { icon -> style.addImage(placeIconId(icon.key), iconBitmap(context, icon.drawable, onPlace)) }
        installPucks(style, context)
        TransportMode.entries.forEach { style.addSource(GeoJsonSource(sourceId(it), empty())) }
        style.addSource(GeoJsonSource(PLACES_SOURCE_ID, empty()))
        style.addSource(GeoJsonSource(PICKED_SOURCE_ID, empty()))
        style.addSource(GeoJsonSource(USER_SOURCE_ID, empty()))
        layers(context, night).forEach { style.addLayer(it) }
    }

    private fun empty() = FeatureCollection.fromFeatures(emptyList<Feature>())

    private fun layers(context: Context, night: Boolean): List<Layer> {
        val bus = hex(ContextCompat.getColor(context, R.color.mode_bus))
        val tram = hex(ContextCompat.getColor(context, R.color.mode_tram))
        // Las ubicaciones guardadas llevan el color del tema (ya en su tono claro u oscuro).
        val place = hex(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0))
        val halo = if (night) "#000000" else "#FFFFFF"
        return listOf(
            // Bus a media distancia: cuadradito rojo sin icono y sólo los que no se pisan; de cerca, todos con el bus dentro.
            busDots(LAYER_BUS, TIER_FIRST, BUS_MIN_ZOOM),
            busDots(LAYER_BUS_MORE, TIER_MORE, BUS_MORE_ZOOM),
            badgeLayer(LAYER_BUS_ICON, TransportMode.BUS, PropertyFactory.iconImage(BADGE_BUS)),
            // Tranvía: un punto por parada (no uno por andén) y, de cerca, cada andén con su insignia y el nombre.
            CircleLayer(LAYER_TRAM, sourceId(TransportMode.TRAM)).withProperties(
                PropertyFactory.circleColor(tram),
                PropertyFactory.circleRadius(ramp(11f to 3f, BADGE_ZOOM to 5.5f)),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.5f),
            ).withFilter(Expression.eq(Expression.get(PROP_TIER), TIER_FIRST)).also { it.maxZoom = BADGE_ZOOM },
            badgeLayer(LAYER_TRAM_ICON, TransportMode.TRAM, PropertyFactory.iconImage(BADGE_TRAM)),
            SymbolLayer(LAYER_TRAM_NAME, sourceId(TransportMode.TRAM)).withProperties(
                PropertyFactory.textField(Expression.get(PROP_NAME)),
                PropertyFactory.textFont(arrayOf(MapStyleLoader.FONT_BOLD)),
                PropertyFactory.textSize(11.5f),
                PropertyFactory.textColor(tram),
                PropertyFactory.textHaloColor(halo),
                PropertyFactory.textHaloWidth(1.6f),
                PropertyFactory.textAnchor("top"),
                PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
                PropertyFactory.textMaxWidth(8f),
                PropertyFactory.textOptional(true),
            ).withFilter(Expression.eq(Expression.get(PROP_TIER), TIER_FIRST)).also { it.minZoom = BADGE_ZOOM },
            // Bizi: punto del color de lo que queda, con la bici dentro desde 14; de cerca, insignia con el número.
            CircleLayer(LAYER_BIZI, sourceId(TransportMode.BIZI)).withProperties(
                PropertyFactory.circleColor(Expression.toColor(Expression.get(PROP_COLOR))),
                PropertyFactory.circleRadius(ramp(BIZI_MIN_ZOOM to 3f, BIZI_ICON_ZOOM to 6f, BIZI_LABEL_ZOOM to 8.5f)),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.2f),
                PropertyFactory.circleOpacity(fadeIn(BIZI_MIN_ZOOM)),
                PropertyFactory.circleStrokeOpacity(fadeIn(BIZI_MIN_ZOOM)),
            ).also {
                it.minZoom = BIZI_MIN_ZOOM
                it.maxZoom = BIZI_LABEL_ZOOM
            },
            // De lejos no se leen los números: se ve la bici, con el mismo color que tendría el número.
            iconLayer(LAYER_BIZI_ICON, TransportMode.BIZI, BIZI_ICON_ZOOM to 6f, BIZI_LABEL_ZOOM to 8.5f).also {
                it.minZoom = BIZI_ICON_ZOOM
                it.maxZoom = BIZI_LABEL_ZOOM
            },
            badgeLayer(
                LAYER_BIZI_BADGE, TransportMode.BIZI,
                PropertyFactory.iconImage(Expression.concat(Expression.literal(BIZI_BADGE_PREFIX), Expression.get(PROP_LEVEL))),
            )
                .also { it.minZoom = BIZI_LABEL_ZOOM },
            SymbolLayer(LAYER_BIZI_LABEL, sourceId(TransportMode.BIZI)).withProperties(
                PropertyFactory.textField(Expression.get(PROP_LABEL)),
                PropertyFactory.textSize(12f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textFont(arrayOf(MapStyleLoader.FONT_FIGURES)),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ).also { it.minZoom = BIZI_LABEL_ZOOM },
            // Ubicaciones guardadas: círculo relleno del color del tema con su icono
            // dentro (el mismo que en los botones y en Favoritos) y el nombre debajo.
            CircleLayer(LAYER_PLACES, PLACES_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(placeRadius()),
                PropertyFactory.circleColor(place),
                PropertyFactory.circleStrokeColor(if (night) "#000000" else "#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.5f),
            ),
            SymbolLayer(LAYER_PLACES_ICON, PLACES_SOURCE_ID).withProperties(
                PropertyFactory.iconImage(Expression.get(PROP_ICON)),
                PropertyFactory.iconSize(placeIconSize()),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ).also { it.minZoom = PLACE_ICON_ZOOM },
            // El nombre se oculta sólo si pisaría otro (y de muy lejos).
            SymbolLayer(LAYER_PLACES_LABEL, PLACES_SOURCE_ID).withProperties(
                PropertyFactory.textField(Expression.get(PROP_NAME)),
                PropertyFactory.textSize(11f),
                PropertyFactory.textFont(arrayOf(MapStyleLoader.FONT_BOLD)),
                PropertyFactory.textAnchor("top"),
                PropertyFactory.textOffset(arrayOf(0f, 1.1f)),
                PropertyFactory.textColor(place),
                PropertyFactory.textHaloColor(halo),
                PropertyFactory.textHaloWidth(1.5f),
                PropertyFactory.textMaxWidth(8f),
                PropertyFactory.textAllowOverlap(false),
                PropertyFactory.textPadding(1f),
            ).also { it.minZoom = PLACE_LABEL_ZOOM },
            // El sitio elegido: una chincheta del color del tema, con la punta en el sitio.
            SymbolLayer(LAYER_PICKED, PICKED_SOURCE_ID).withProperties(
                PropertyFactory.iconImage(PICKED_PIN),
                PropertyFactory.iconAnchor("bottom"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
            // Haz hacia donde mira el móvil, debajo del punto (gira con el mapa, no con la pantalla).
            // Andando, un abanico; en un vehículo, una flecha en el borde de su insignia.
            SymbolLayer(LAYER_USER_HEADING, USER_SOURCE_ID).withProperties(
                PropertyFactory.iconImage(Expression.concat(Expression.literal("puck-dir-"), Expression.get(PROP_PUCK))),
                PropertyFactory.iconRotate(Expression.get(PROP_BEARING)),
                PropertyFactory.iconRotationAlignment("map"),
                PropertyFactory.iconPitchAlignment("map"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ).withFilter(Expression.has(PROP_BEARING)),
            SymbolLayer(LAYER_USER, USER_SOURCE_ID).withProperties(
                PropertyFactory.iconImage(Expression.concat(Expression.literal("puck-"), Expression.get(PROP_PUCK))),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
    }

    private fun iconId(mode: TransportMode) = "icon-${mode.name.lowercase()}"

    private fun placeIconId(key: String) = "place-$key"

    /**
     * El icono del modo dentro de su círculo, a un 125 % del radio: crece con
     * el zoom igual que el círculo, para que siempre quepa. Siempre blanco.
     */
    private fun iconLayer(id: String, mode: TransportMode, vararg radius: Pair<Float, Float>): SymbolLayer =
        SymbolLayer(id, sourceId(mode)).withProperties(
            // Nombre de imagen como texto a secas: con Expression.literal no lo encuentra.
            PropertyFactory.iconImage(iconId(mode)),
            PropertyFactory.iconSize(ramp(*radius.map { (zoom, r) -> zoom to r * 1.25f / ICON_DP }.toTypedArray())),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        )

    /**
     * Cuadraditos de bus de un [tier], desde [minZoom] (con un fundido corto)
     * hasta las insignias: la misma insignia, pequeña y sin el icono.
     */
    private fun busDots(id: String, tier: Int, minZoom: Float): SymbolLayer =
        SymbolLayer(id, sourceId(TransportMode.BUS)).withProperties(
            PropertyFactory.iconImage(BADGE_BUS_SMALL),
            PropertyFactory.iconSize(ramp(BUS_MIN_ZOOM to 0.75f, BADGE_ZOOM to 1f)),
            PropertyFactory.iconOpacity(fadeIn(minZoom)),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ).withFilter(Expression.eq(Expression.get(PROP_TIER), tier)).also {
            it.minZoom = minZoom
            it.maxZoom = BADGE_ZOOM
        }

    /** Insignias de cerca: todas las paradas, sin apartar ninguna, algo más pequeñas al empezar. */
    private fun badgeLayer(id: String, mode: TransportMode, image: PropertyValue<*>): SymbolLayer =
        SymbolLayer(id, sourceId(mode)).withProperties(
            image,
            PropertyFactory.iconSize(ramp(BADGE_ZOOM to 0.85f, 17f to 1f)),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ).also { it.minZoom = BADGE_ZOOM }

    /** Opacidad que pasa de 0 a 1 en el primer medio nivel de zoom: aparecen sin saltos. */
    private fun fadeIn(from: Float): Expression = ramp(from to 0f, from + 0.4f to 1f)

    private fun ramp(vararg stops: Pair<Float, Float>): Expression = Expression.interpolate(
        Expression.linear(), Expression.zoom(), *stops.map { (zoom, value) -> Expression.stop(zoom, value) }.toTypedArray(),
    )

    private const val BADGE_BUS = "badge-bus"
    private const val BADGE_BUS_SMALL = "badge-bus-small"
    private const val BADGE_BUS_SMALL_DP = 12f
    private const val BADGE_TRAM = "badge-tram"
    private const val BIZI_BADGE_PREFIX = "badge-bizi-"
    private const val BADGE_BUS_DP = 21f
    private const val BADGE_TRAM_DP = 23f
    private const val BADGE_BIZI_DP = 25f

    private fun biziBadgeId(level: AvailabilityLevel) = BIZI_BADGE_PREFIX + level.name.lowercase()

    /**
     * Insignia de parada, como el cursor de los vehículos: relleno del color
     * del modo, borde blanco, sombra suave y el icono en blanco. El bus va en
     * un cuadrado redondeado y el resto en círculo, para distinguirlos también
     * sin color. Sin [symbol], sólo la insignia (las Bizi llevan el número encima).
     */
    private fun badge(context: Context, fill: Int, @DrawableRes symbol: Int?, square: Boolean, sizeDp: Float): Bitmap {
        val density = context.resources.displayMetrics.density
        val shadow = 2.5f * density
        val shape = sizeDp * density
        val size = kotlin.math.ceil(shape + 2 * shadow).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val border = 1.6f * density
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(2f * density, 0f, 0.8f * density, 0x55000000)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
        if (square) {
            val corner = shape * 0.28f
            canvas.drawRoundRect(c - shape / 2, c - shape / 2, c + shape / 2, c + shape / 2, corner, corner, ring)
            val inner = shape / 2 - border
            canvas.drawRoundRect(c - inner, c - inner, c + inner, c + inner, corner - border, corner - border, body)
        } else {
            canvas.drawCircle(c, c, shape / 2, ring)
            canvas.drawCircle(c, c, shape / 2 - border, body)
        }
        if (symbol != null) {
            val iconSize = (shape * 0.6f).toInt()
            val icon = requireNotNull(AppCompatResources.getDrawable(context, symbol)).mutate()
            icon.setTint(ICON_LIGHT)
            canvas.drawBitmap(icon.toBitmap(iconSize, iconSize), c - iconSize / 2f, c - iconSize / 2f, null)
        }
        return bitmap
    }

    /** Un icono vectorial pintado del [color] dado, a [ICON_DP] dp. */
    private fun iconBitmap(context: Context, @DrawableRes drawable: Int, color: Int): Bitmap {
        val size = (ICON_DP * context.resources.displayMetrics.density).toInt()
        val icon = requireNotNull(AppCompatResources.getDrawable(context, drawable)).mutate()
        icon.setTint(color)
        return icon.toBitmap(size, size)
    }

    /** Radio del punto de una ubicación: pequeño de lejos y [PLACE_RADIUS_DP] de cerca. */
    private fun placeRadius(): Expression = Expression.interpolate(
        Expression.linear(), Expression.zoom(),
        Expression.stop(12, 4f), Expression.stop(PLACE_ICON_ZOOM, 7.5f), Expression.stop(17, PLACE_RADIUS_DP),
    )

    /** El icono crece con el punto (a un 125 % del radio, como el de las paradas). */
    private fun placeIconSize(): Expression = Expression.interpolate(
        Expression.linear(), Expression.zoom(),
        Expression.stop(PLACE_ICON_ZOOM, 7.5f * 1.25f / ICON_DP), Expression.stop(17, PLACE_RADIUS_DP * 1.25f / ICON_DP),
    )

    /** Se llama fuera del hilo principal: con 1 270 postes no es gratis. */
    fun features(context: Context, stops: List<Stop>, riding: Boolean): FeatureCollection {
        val colors = AvailabilityLevel.entries.associateWith { hex(ContextCompat.getColor(context, ModeStyle.availability(it))) }
        val tiers = tiers(stops)
        return FeatureCollection.fromFeatures(
            stops.mapIndexed { index, stop ->
                Feature.fromGeometry(Point.fromLngLat(stop.position.longitude, stop.position.latitude)).apply {
                    addStringProperty(PROP_KEY, stop.key.encode())
                    addNumberProperty(PROP_TIER, tiers[index])
                    if (stop.mode == TransportMode.TRAM) addStringProperty(PROP_NAME, stop.name)
                    if (stop is BiziStation) {
                        val level = if (riding) BiziAvailability.forDocks(stop) else BiziAvailability.forBikes(stop)
                        addStringProperty(PROP_COLOR, colors.getValue(level))
                        addStringProperty(PROP_LEVEL, level.name.lowercase())
                        addStringProperty(PROP_LABEL, (if (riding) stop.docksAvailable else stop.bikesAvailable).toString())
                    }
                }
            },
        )
    }

    /**
     * Desde qué zoom sale cada parada como punto, para que no se amontonen:
     * - bus: se recorren en orden y un poste sale en el primer tier en el que
     *   no queda a menos de la separación de otro ya puesto (60 m a 13.5, 30 m
     *   a 14.5); si no, sólo de cerca, como insignia;
     * - tranvía: un punto por parada (el primer andén de cada nombre); los demás
     *   andenes, sólo de cerca.
     * Las Bizi están separadas de por sí: todas en el primero.
     */
    internal fun tiers(stops: List<Stop>): List<Int> {
        val tiers = MutableList(stops.size) { TIER_FIRST }
        val seenTram = HashSet<String>()
        val placed = listOf(ArrayList<Coordinates>(), ArrayList<Coordinates>())
        val spacing = listOf(BUS_SPACING_FAR_M, BUS_SPACING_NEAR_M)
        stops.forEachIndexed { index, stop ->
            tiers[index] = when (stop.mode) {
                TransportMode.TRAM -> if (seenTram.add(stop.name)) TIER_FIRST else TIER_BADGE_ONLY
                TransportMode.BUS -> {
                    val tier = spacing.indices.firstOrNull { t ->
                        placed.subList(0, t + 1).none { level -> level.any { it.distanceTo(stop.position) < spacing[t] } }
                    }
                    tier?.let { placed[it].add(stop.position) }
                    tier ?: TIER_BADGE_ONLY
                }
                TransportMode.BIZI -> TIER_FIRST
            }
        }
        return tiers
    }

    /**
     * La posición propia, con hacia dónde apunta el móvil si se sabe. [vehicle]:
     * en qué se va (confirmado en la navegación); el cursor pasa a ser la
     * insignia de ese modo, para que se vea de un vistazo.
     */
    fun user(position: Coordinates?, bearing: Float?, vehicle: LegMode? = null): FeatureCollection = FeatureCollection.fromFeatures(
        listOfNotNull(
            position?.let {
                Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)).apply {
                    addStringProperty(PROP_PUCK, puckKey(vehicle))
                    bearing?.let { degrees -> addNumberProperty(PROP_BEARING, degrees) }
                }
            },
        ),
    )

    private val vehicles = listOf(LegMode.BIZI, LegMode.BUS, LegMode.TRAM)

    private fun puckKey(vehicle: LegMode?): String = vehicle?.takeIf { it in vehicles }?.name?.lowercase() ?: PUCK_WALK

    /**
     * Los cursores, como en los navegadores de ahora: andando, un punto azul
     * con borde blanco, sombra suave y halo; en un vehículo, un círculo de su
     * color con su icono, y la dirección como una flecha en el borde (el
     * icono no gira: una bici del revés no se entiende).
     */
    private fun installPucks(style: Style, context: Context) {
        style.addImage(PICKED_PIN, pickedPin(context))
        style.addImage("puck-$PUCK_WALK", walkPuck(context))
        style.addImage("puck-dir-$PUCK_WALK", headingCone(context))
        vehicles.forEach { mode ->
            val color = ContextCompat.getColor(context, JourneyViews.color(mode))
            style.addImage("puck-${puckKey(mode)}", vehiclePuck(context, mode, color))
            style.addImage("puck-dir-${puckKey(mode)}", directionArrow(context, color))
        }
    }

    /**
     * Chincheta del sitio elegido, con la forma del "location_on" de Material
     * Symbols (cabeza redonda y punta que se estrecha en curva, bien
     * proporcionadas): relleno del color principal del tema, borde blanco,
     * sombra suave, un punto grande del color "sobre principal" y una sombrita
     * en el suelo bajo la punta. Distinta de las paradas (círculos por modo).
     */
    private fun pickedPin(context: Context): Bitmap {
        val density = context.resources.displayMetrics.density
        val primary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0)
        val onPrimary = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, 0xFFFFFFFF.toInt())
        // La silueta ocupa x 4..20, y 2..22 en la rejilla de 24 de Material Symbols; cabeza centrada en (12, 10.2).
        val unit = 1.45f * density
        val pad = 3f * density
        val width = 16 * unit + 2 * pad
        val height = 20 * unit + pad + 2 * density
        val bitmap = createBitmap(kotlin.math.ceil(width).toInt(), kotlin.math.ceil(height).toInt())
        val canvas = Canvas(bitmap)
        val shape = androidx.core.graphics.PathParser.createPathFromPathData(PIN_PATH)
        shape.transform(android.graphics.Matrix().apply {
            setTranslate(-4f, -2f)
            postScale(unit, unit)
            postTranslate(pad, pad)
        })
        val tipX = width / 2f
        val tipY = pad + 20 * unit
        canvas.drawOval(tipX - 5 * density, tipY - 1.5f * density, tipX + 5 * density, tipY + 1.5f * density,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 })
        canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 4f * density // 2 dp de borde a cada lado
            strokeJoin = Paint.Join.ROUND
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(3 * density, 0f, 1.5f * density, 0x55000000)
        })
        canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary })
        canvas.drawCircle(tipX, pad + 8.2f * unit, 3.1f * unit, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = onPrimary })
        return bitmap
    }

    private fun walkPuck(context: Context): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (PUCK_WALK_DP * density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        // Halo claro alrededor, para encontrar el punto sobre cualquier fondo.
        canvas.drawCircle(c, c, c, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x261A73E8 })
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(3 * density, 0f, 1 * density, 0x55000000)
        }
        canvas.drawCircle(c, c, 9.5f * density, ring)
        canvas.drawCircle(c, c, 7f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = USER_COLOR })
        return bitmap
    }

    private fun vehiclePuck(context: Context, mode: LegMode, modeColor: Int): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (PUCK_VEHICLE_DP * density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        canvas.drawCircle(c, c, c, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (modeColor and 0x00FFFFFF) or 0x30000000 })
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(4 * density, 0f, 1.5f * density, 0x66000000)
        }
        canvas.drawCircle(c, c, 15f * density, ring)
        canvas.drawCircle(c, c, 12.5f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = modeColor })
        val iconSize = (15 * density).toInt()
        val icon = requireNotNull(AppCompatResources.getDrawable(context, JourneyViews.icon(mode))).mutate()
        icon.setTint(ICON_LIGHT)
        canvas.drawBitmap(icon.toBitmap(iconSize, iconSize), c - iconSize / 2f, c - iconSize / 2f, null)
        return bitmap
    }

    /** Flecha que asoma por encima de la insignia del vehículo; MapLibre la gira hacia donde se mira. */
    private fun directionArrow(context: Context, modeColor: Int): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (PUCK_VEHICLE_DP * density).toInt()
        val bitmap = createBitmap(size, size)
        val c = size / 2f
        val tip = c - 23f * density
        val base = c - 14f * density
        val half = 7f * density
        val arrow = Path().apply {
            moveTo(c, tip)
            lineTo(c + half, base)
            quadTo(c, base - 2.5f * density, c - half, base)
            close()
        }
        val canvas = Canvas(bitmap)
        canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            strokeJoin = Paint.Join.ROUND
            setShadowLayer(2 * density, 0f, 0.5f * density, 0x55000000)
        })
        canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = modeColor })
        return bitmap
    }

    /**
     * Haz en abanico (unos 70°) que sale del centro hacia arriba y se
     * difumina: el centro de la imagen es la posición; MapLibre lo gira.
     */
    private fun headingCone(context: Context): Bitmap {
        val size = (HEADING_DP * 2 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(c, c, c, intArrayOf(0xB31A73E8.toInt(), 0x401A73E8, 0x001A73E8), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        val wedge = Path().apply {
            moveTo(c, c)
            arcTo(0f, 0f, size.toFloat(), size.toFloat(), -90f - CONE_DEGREES / 2, CONE_DEGREES, false)
            close()
        }
        Canvas(bitmap).drawPath(wedge, paint)
        return bitmap
    }

    private const val CONE_DEGREES = 70f
    private const val PUCK_WALK_DP = 32f
    private const val PUCK_VEHICLE_DP = 52f

    fun point(position: Coordinates?): FeatureCollection = FeatureCollection.fromFeatures(
        listOfNotNull(position?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }),
    )

    fun places(places: List<SavedPlace>): FeatureCollection = FeatureCollection.fromFeatures(
        places.map { place ->
            Feature.fromGeometry(Point.fromLngLat(place.position.longitude, place.position.latitude)).apply {
                addStringProperty(PROP_NAME, place.name)
                addStringProperty(PROP_PLACE_ID, place.id)
                addStringProperty(PROP_ICON, placeIconId(PlaceIcon.of(place.icon).key))
            }
        },
    )

    fun hex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)
}
