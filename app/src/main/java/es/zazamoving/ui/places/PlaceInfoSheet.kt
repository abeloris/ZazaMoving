package es.zazamoving.ui.places

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.net.toUri
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.geocode.PoiDetails
import es.zazamoving.core.geocode.Pois
import es.zazamoving.core.share.PlaceLinks
import es.zazamoving.databinding.ItemPlacePickBinding
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.common.dp
import java.net.URLEncoder

/**
 * "Más info" de un sitio: ZazaMoving es para moverse, así que horarios,
 * reseñas o teléfono se miran en otra app (de mapas o el navegador).
 */
object PlaceInfoSheet {

    /** Una línea con lo que se sabe del sitio en OSM: "L-V 09:00-14:00 · 976 30 12 71 · Accesible". */
    fun summary(context: Context, details: PoiDetails): String = listOfNotNull(
        details.openingHours?.let { Pois.readableHours(it) },
        details.phone,
        context.getString(R.string.place_info_accessible).takeIf { details.wheelchair == true },
    ).joinToString(" · ")

    fun show(context: Context, point: PlacePoint, placeholder: String, details: PoiDetails? = null) {
        val position = point.position ?: return
        val name = point.name.takeIf { it != placeholder }.orEmpty()
        val address = point.detail
        val sheet = BottomSheetDialog(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, context.dp(16f))
        }
        column.addView(BottomSheetDragHandleView(context))
        column.addView(
            TextView(context).apply {
                text = name.ifEmpty { context.getString(R.string.map_point) }
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
                setPadding(context.dp(24f), 0, context.dp(24f), context.dp(4f))
            },
        )
        column.addView(
            TextView(context).apply {
                setText(R.string.place_info_hint)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(context.dp(24f), 0, context.dp(24f), context.dp(8f))
            },
        )
        // Lo que dice OpenStreetMap del sitio, si hay algo: horario completo, teléfono y web.
        details?.let { summary(context, it) }?.takeIf { it.isNotEmpty() }?.let { text ->
            column.addView(
                TextView(context).apply {
                    this.text = text
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    setTextColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
                    setPadding(context.dp(24f), 0, context.dp(24f), context.dp(8f))
                },
            )
        }
        fun option(@DrawableRes icon: Int, label: String, action: () -> Unit) {
            val row = ItemPlacePickBinding.inflate(LayoutInflater.from(context), column, true)
            row.icon.setImageResource(icon)
            row.name.text = label
            row.root.setOnClickListener {
                sheet.dismiss()
                action()
            }
        }
        fun option(@DrawableRes icon: Int, label: Int, action: () -> Unit) = option(icon, context.getString(label), action)
        details?.phone?.let { phone ->
            option(R.drawable.ic_phone, context.getString(R.string.place_info_call, phone)) {
                open(context, Intent(Intent.ACTION_DIAL, "tel:${phone.replace(" ", "")}".toUri()))
            }
        }
        details?.website?.let { web ->
            option(R.drawable.ic_place_public, R.string.place_info_website) {
                open(context, Intent(Intent.ACTION_VIEW, (if (web.startsWith("http")) web else "https://$web").toUri()))
            }
        }
        option(R.drawable.ic_map, R.string.place_info_maps_app) {
            open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.geoUri(position, name).toUri()), chooser = true, excludeSelf = true)
        }
        option(R.drawable.ic_open_in_new, R.string.place_info_google) {
            open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.googleMaps(position, name, address).toUri()))
        }
        if (point.osmRef != null) {
            option(R.drawable.ic_info, R.string.place_info_osm) {
                open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.openStreetMap(position, point.osmRef).toUri()))
            }
        }
        PlaceLinks.searchText(name, address)?.let { query ->
            option(R.drawable.ic_search, R.string.place_info_web) { webSearch(context, query) }
        }
        option(R.drawable.ic_share, R.string.place_info_share) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, PlaceLinks.shareText(position, name))
            }
            open(context, send, chooser = true)
        }
        sheet.setContentView(column)
        sheet.show()
    }

    /** El buscador del móvil; si no hay, la web de DuckDuckGo en el navegador. */
    private fun webSearch(context: Context, query: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
        } catch (e: ActivityNotFoundException) {
            open(context, Intent(Intent.ACTION_VIEW, ("https://duckduckgo.com/?q=" + URLEncoder.encode(query, "UTF-8")).toUri()))
        }
    }

    private fun open(context: Context, intent: Intent, chooser: Boolean = false, excludeSelf: Boolean = false) {
        try {
            val target = if (chooser) {
                Intent.createChooser(intent, null).apply {
                    // ZazaMoving también abre geo:, pero aquí se quiere otra app.
                    if (excludeSelf) {
                        putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
                    }
                }
            } else {
                intent
            }
            context.startActivity(target)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.place_info_no_app, Toast.LENGTH_SHORT).show()
        }
    }
}
