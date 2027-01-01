package es.zazamoving.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.DrawableRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import es.zazamoving.R
import es.zazamoving.core.designsystem.theme.isPureBlack
import es.zazamoving.core.geo.GeoBounds
import es.zazamoving.ui.common.argb
import es.zazamoving.ui.common.colorScheme
import es.zazamoving.ui.common.isNightMode
import java.io.File
import org.maplibre.android.maps.Style
import es.zazamoving.core.designsystem.R as DR

/**
 * Mapa base incluido en la app: teselas de OpenStreetMap (assets/map/zaragoza.mbtiles,
 * de tools/map_tiles.py) y estilo (assets/map/style.json, derivado de Roue Libre). Los huecos
 * `{{...}}` del estilo se rellenan al cargar: colores del tema y ruta de las teselas.
 */
object MapStyleLoader {

    private const val STYLE_ASSET = "map/style.json"
    private const val TILES_ASSET = "map/zaragoza.mbtiles"
    private const val TILES_PLACEHOLDER = "{{tilesPath}}"

    /**
     * Nombre del fichero instalado. Súbelo al cambiar las teselas del APK
     * para que se copien de nuevo (y se borre el anterior).
     */
    private const val TILES_FILE = "zaragoza-2026-12.mbtiles"

    /**
     * Colores que no dependen del tema: el agua es azul y los parques verdes
     * con cualquier color elegido, o el mapa dejaría de leerse.
     */
    private val FIXED_COLOURS: Map<String, Int> = mapOf(
        "map_water" to R.color.map_water,
        "map_greenery" to R.color.map_greenery,
        "map_wood" to R.color.map_wood,
        "map_water_label" to R.color.map_water_label,
        "map_greenery_label" to R.color.map_greenery_label,
        "map_road_motorway" to R.color.map_road_motorway,
        "map_road_primary" to R.color.map_road_primary,
        // Las vías del tranvía, suaves en su color: se sigue el recorrido de un vistazo.
        "map_tram" to R.color.mode_tram,
    )

    /**
     * Colores del mapa sacados del tema, para que combine con la app; carriles bici en
     * el terciario, que no se confunde con las rutas.
     */
    private fun themeColours(context: Context): Map<String, Int> {
        val night = context.isNightMode
        val scheme = context.colorScheme
        fun attr(pick: (ColorScheme) -> Color) = scheme.argb(pick)
        // Con negro puro, la tierra también.
        val land = attr(if (scheme.isPureBlack) ColorScheme::surface else ColorScheme::surfaceContainer)
        return mapOf(
            "map_land" to land,
            // Escalonado para que se distinga todo: de día, suelo < edificios y calles
            // blancas con borde; de noche, suelo < edificios < calles < avenidas, con
            // bordes más oscuros que el suelo para que las calles se recorten.
            "map_building" to attr(if (night) ColorScheme::surfaceContainerHigh else ColorScheme::surfaceContainerHighest),
            "map_building_edge" to attr(if (night) ColorScheme::surfaceContainerHighest else ColorScheme::outlineVariant),
            "map_road_major" to attr(if (night) ColorScheme::outlineVariant else ColorScheme::surfaceContainerLowest),
            "map_road_minor" to attr(if (night) ColorScheme::surfaceBright else ColorScheme::surfaceContainerLowest),
            "map_road_major_edge" to attr(if (night) ColorScheme::surfaceContainerLowest else ColorScheme::outline),
            "map_road_minor_edge" to attr(if (night) ColorScheme::surfaceContainerLow else ColorScheme::outlineVariant),
            "map_path" to attr(ColorScheme::outline),
            "map_rail" to attr(ColorScheme::outline),
            // Borde de los puentes: más oscuro que el de las avenidas, para ver dónde se cruza el río.
            "map_bridge_edge" to attr(if (night) ColorScheme::outline else ColorScheme::onSurfaceVariant),
            "map_boundary" to attr(ColorScheme::outlineVariant),
            // Carril bici como en la calle: banda de color con borde del color de la
            // calzada y, de cerca, la línea discontinua del centro y bicis pintadas.
            "map_cycleway" to attr(ColorScheme::tertiary),
            "map_cycleway_casing" to attr(if (night) ColorScheme::surfaceBright else ColorScheme::surfaceContainerLowest),
            "map_cycleway_mark" to attr(ColorScheme::onTertiary),
            "map_label" to attr(ColorScheme::onSurfaceVariant),
            "map_label_strong" to attr(ColorScheme::onSurface),
            "map_label_halo" to land,
        )
    }

    /**
     * Las imágenes que usa el propio estilo: la bici pintada en los carriles
     * bici (un círculo del color del carril con la bici dentro y borde de la
     * calzada), del tema actual. Se llama al cargar el estilo.
     */
    fun installImages(style: Style, context: Context) {
        val night = context.isNightMode
        val fill = context.colorScheme.argb { it.tertiary }
        val mark = context.colorScheme.argb { it.onTertiary }
        val ring = context.colorScheme.argb(if (night) ColorScheme::surfaceBright else ColorScheme::surfaceContainerLowest)
        val size = (18 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ring
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = fill
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 9f, paint)
        val icon = ContextCompat.getDrawable(context, DR.drawable.ic_place_pedal_bike)!!.mutate()
        icon.setTint(mark)
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        style.addImage(CYCLEWAY_BIKE_IMAGE, bitmap)
        style.addImage(STATION_TRAIN_IMAGE, stationIcon(context, DR.drawable.ic_place_train))
        style.addImage(STATION_BUS_IMAGE, stationIcon(context, DR.drawable.ic_bus))
        LANDMARKS.forEach { (kind, pair) -> style.addImage("landmark-$kind", landmarkIcon(context, pair.first, pair.second, ring)) }
    }

    /**
     * Sitios de referencia (capa "landmark-labels" del estilo): un color fijo por tipo, ni rojo,
     * ni verde, ni turquesa (son del bus, el tranvía y la Bizi). Nada de tiendas ni bares.
     */
    private val LANDMARKS = mapOf(
        "health" to (DR.drawable.ic_place_medical_services to 0xFFD6336C.toInt()),
        "education" to (DR.drawable.ic_place_school to 0xFF5B6CC9.toInt()),
        "museum" to (DR.drawable.ic_place_museum to 0xFF9C4DCC.toInt()),
        "worship" to (DR.drawable.ic_place_church to 0xFF7A6F69.toInt()),
        "market" to (DR.drawable.ic_place_storefront to 0xFFE67700.toInt()),
        "stadium" to (DR.drawable.ic_place_stadium to 0xFF2F8FD1.toInt()),
    )

    /** Círculo del color del tipo, con borde del fondo del mapa y el símbolo en blanco. */
    private fun landmarkIcon(context: Context, @DrawableRes symbol: Int, fill: Int, ring: Int): Bitmap {
        val size = (20 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ring
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = fill
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 12f, paint)
        val icon = ContextCompat.getDrawable(context, symbol)!!.mutate()
        icon.setTint(0xFFFFFFFF.toInt())
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        return bitmap
    }

    /** Icono de estación (tren o autobuses): círculo claro con borde y el símbolo dentro, del tema actual. */
    private fun stationIcon(context: Context, @DrawableRes symbol: Int): Bitmap {
        val ring = context.colorScheme.argb { it.onSurfaceVariant }
        val fill = context.colorScheme.argb { it.surfaceContainerLowest }
        val mark = context.colorScheme.argb { it.onSurface }
        val size = (22 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ring
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = fill
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 14f, paint)
        val icon = ContextCompat.getDrawable(context, symbol)!!.mutate()
        icon.setTint(mark)
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        return bitmap
    }

    private const val CYCLEWAY_BIKE_IMAGE = "cycleway-bike"
    private const val STATION_TRAIN_IMAGE = "station-train"
    private const val STATION_BUS_IMAGE = "station-bus"

    /**
     * Lo que cubren las teselas (el "bounds" de su metadato): Zaragoza y su
     * área (las estaciones Bizi más 3 km). La
     * pantalla no puede salir de aquí. Cambiarlo si se cambian las teselas.
     */
    val TILES_AREA = GeoBounds(north = 41.714955, east = -0.786982, south = 41.581231, west = -0.998425)

    /** Las fuentes van dentro del APK (assets/glyphs), con licencia SIL OFL. */
    /** Capa de edificios en 3D del estilo: oculta hasta que se inclina el mapa (ver MapController.render3d). */
    const val BUILDINGS_3D_LAYER = "buildings-3d"

    const val FONT_BOLD = "Atkinson Hyperlegible Bold"

    /** Sólo cifras: para el número de bicis o anclajes. */
    const val FONT_FIGURES = "Bricolage Grotesque Bold"

    /**
     * El estilo listo para MapLibre. Lee y copia ficheros: llamar fuera del hilo
     * principal. [context] debe ser el de una vista, para que los colores sean
     * los del tema actual (claro u oscuro).
     */
    fun load(context: Context): String {
        var style = context.assets.open(STYLE_ASSET).bufferedReader().use { it.readText() }
        val colours = FIXED_COLOURS.mapValues { ContextCompat.getColor(context, it.value) } + themeColours(context)
        for ((token, colour) in colours) {
            style = style.replace("{{$token}}", hex(colour))
        }
        return style.replace(TILES_PLACEHOLDER, installedTiles(context).absolutePath)
    }

    /** Copia las teselas del APK al almacenamiento de la app la primera vez (MapLibre necesita un fichero). */
    private fun installedTiles(context: Context): File {
        val directory = File(context.filesDir, "map").apply { mkdirs() }
        val target = File(directory, TILES_FILE)
        if (!target.exists()) {
            val temp = File(directory, "$TILES_FILE.tmp")
            context.assets.open(TILES_ASSET).use { input -> temp.outputStream().use { input.copyTo(it) } }
            temp.renameTo(target)
            directory.listFiles { f -> f.name != TILES_FILE }?.forEach { it.delete() }
        }
        return target
    }

    private fun hex(colour: Int): String = String.format("#%06X", colour and 0xFFFFFF)
}
