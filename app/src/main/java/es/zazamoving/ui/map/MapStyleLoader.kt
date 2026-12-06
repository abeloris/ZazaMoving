package es.zazamoving.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.geo.GeoBounds
import es.zazamoving.ui.common.isNightMode
import java.io.File
import org.maplibre.android.maps.Style

/**
 * Prepara el mapa base, que va dentro de la app: teselas vectoriales de
 * Zaragoza (assets/map/zaragoza.mbtiles, de OpenStreetMap) y el estilo
 * (assets/map/style.json). Estilo y cargador vienen de Roue Libre (GPLv3).
 *
 * El estilo lleva huecos `{{...}}` para lo que no se sabe hasta ejecutar: los
 * colores, que dependen del tema, y la ruta del fichero de teselas.
 */
object MapStyleLoader {

    private const val STYLE_ASSET = "map/style.json"
    private const val TILES_ASSET = "map/zaragoza.mbtiles"
    private const val TILES_PLACEHOLDER = "{{tilesPath}}"

    /**
     * Nombre del fichero instalado. Súbelo al cambiar las teselas del APK
     * para que se copien de nuevo (y se borre el anterior).
     */
    private const val TILES_FILE = "zaragoza-2026-08.mbtiles"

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
     * El resto sale de los colores del tema (los de la paleta elegida, o los
     * del fondo de pantalla): suelo, edificios, calles y textos son las mismas
     * superficies, bordes y textos que el resto de la app, teñidos de su color,
     * y los carriles bici van en el color terciario del tema (combina con el
     * principal sin confundirse con él ni con las rutas). Así el mapa combina
     * con la app.
     */
    private fun themeColours(context: Context): Map<String, Int> {
        val night = context.isNightMode
        fun attr(id: Int) = MaterialColors.getColor(context, id, 0)
        val land = attr(MR.attr.colorSurfaceContainer)
        return mapOf(
            "map_land" to land,
            // Escalonado para que se distinga todo: de día, suelo < edificios y calles
            // blancas con borde; de noche, suelo < edificios < calles < avenidas, con
            // bordes más oscuros que el suelo para que las calles se recorten.
            "map_building" to attr(if (night) MR.attr.colorSurfaceContainerHigh else MR.attr.colorSurfaceContainerHighest),
            "map_building_edge" to attr(if (night) MR.attr.colorSurfaceContainerHighest else MR.attr.colorOutlineVariant),
            "map_road_major" to attr(if (night) MR.attr.colorOutlineVariant else MR.attr.colorSurfaceContainerLowest),
            "map_road_minor" to attr(if (night) MR.attr.colorSurfaceBright else MR.attr.colorSurfaceContainerLowest),
            "map_road_major_edge" to attr(if (night) MR.attr.colorSurfaceContainerLowest else MR.attr.colorOutline),
            "map_road_minor_edge" to attr(if (night) MR.attr.colorSurfaceContainerLow else MR.attr.colorOutlineVariant),
            "map_path" to attr(MR.attr.colorOutline),
            "map_rail" to attr(MR.attr.colorOutline),
            // Borde de los puentes: más oscuro que el de las avenidas, para ver dónde se cruza el río.
            "map_bridge_edge" to attr(if (night) MR.attr.colorOutline else MR.attr.colorOnSurfaceVariant),
            "map_boundary" to attr(MR.attr.colorOutlineVariant),
            // Carril bici como en la calle: banda de color con borde del color de la
            // calzada y, de cerca, la línea discontinua del centro y bicis pintadas.
            "map_cycleway" to attr(MR.attr.colorTertiary),
            "map_cycleway_casing" to attr(if (night) MR.attr.colorSurfaceBright else MR.attr.colorSurfaceContainerLowest),
            "map_cycleway_mark" to attr(MR.attr.colorOnTertiary),
            "map_label" to attr(MR.attr.colorOnSurfaceVariant),
            "map_label_strong" to attr(MR.attr.colorOnSurface),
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
        val fill = MaterialColors.getColor(context, MR.attr.colorTertiary, 0)
        val mark = MaterialColors.getColor(context, MR.attr.colorOnTertiary, 0)
        val ring = MaterialColors.getColor(context, if (night) MR.attr.colorSurfaceBright else MR.attr.colorSurfaceContainerLowest, 0)
        val size = (18 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ring
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = fill
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 9f, paint)
        val icon = AppCompatResources.getDrawable(context, R.drawable.ic_place_pedal_bike)!!.mutate()
        icon.setTint(mark)
        val inset = size / 4
        canvas.drawBitmap(icon.toBitmap(size - 2 * inset, size - 2 * inset), inset.toFloat(), inset.toFloat(), null)
        style.addImage(CYCLEWAY_BIKE_IMAGE, bitmap)
        style.addImage(STATION_TRAIN_IMAGE, stationIcon(context, R.drawable.ic_place_train))
        style.addImage(STATION_BUS_IMAGE, stationIcon(context, R.drawable.ic_bus))
    }

    /** Icono de estación (tren o autobuses): círculo claro con borde y el símbolo dentro, del tema actual. */
    private fun stationIcon(context: Context, @DrawableRes symbol: Int): Bitmap {
        val ring = MaterialColors.getColor(context, MR.attr.colorOnSurfaceVariant, 0)
        val fill = MaterialColors.getColor(context, MR.attr.colorSurfaceContainerLowest, 0)
        val mark = MaterialColors.getColor(context, MR.attr.colorOnSurface, 0)
        val size = (22 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ring
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = fill
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 14f, paint)
        val icon = AppCompatResources.getDrawable(context, symbol)!!.mutate()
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
    /** Capa de edificios en 3D del estilo: oculta hasta que se inclina el mapa (ver MapFragment.render3d). */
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
