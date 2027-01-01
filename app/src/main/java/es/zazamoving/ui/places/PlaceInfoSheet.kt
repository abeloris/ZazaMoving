package es.zazamoving.ui.places

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import es.zazamoving.core.geocode.PoiDetails
import es.zazamoving.core.geocode.Pois
import es.zazamoving.core.share.PlaceLinks
import es.zazamoving.data.places.PlacePoint
import es.zazamoving.feature.map.InfoOption
import es.zazamoving.feature.map.PlaceInfo
import es.zazamoving.ui.MainActivity
import es.zazamoving.ui.common.showComposeSheet
import java.net.URLEncoder
import es.zazamoving.core.designsystem.R as DR
import es.zazamoving.core.ui.R as UiR

/**
 * "Más info" de un sitio: ZazaMoving es para moverse, así que horarios,
 * reseñas o teléfono se miran en otra app (de mapas o el navegador).
 */
object PlaceInfoSheet {

    /** Una línea con lo que se sabe del sitio en OSM: "L-V 09:00-14:00 · 976 30 12 71 · Accesible". */
    fun summary(context: Context, details: PoiDetails): String = listOfNotNull(
        details.openingHours?.let { Pois.readableHours(it) },
        details.phone,
        context.getString(UiR.string.place_info_accessible).takeIf { details.wheelchair == true },
    ).joinToString(" · ")

    fun show(activity: ComponentActivity, point: PlacePoint, placeholder: String, details: PoiDetails? = null) {
        val position = point.position ?: return
        val context: Context = activity
        val name = point.name.takeIf { it != placeholder }.orEmpty()
        val address = point.detail
        val options = buildList {
            details?.phone?.let { phone ->
                add(InfoOption(DR.drawable.ic_phone, context.getString(UiR.string.place_info_call, phone)) {
                    open(context, Intent(Intent.ACTION_DIAL, "tel:${phone.replace(" ", "")}".toUri()))
                })
            }
            details?.website?.let { web ->
                add(InfoOption(DR.drawable.ic_place_public, context.getString(UiR.string.place_info_website)) {
                    open(context, Intent(Intent.ACTION_VIEW, (if (web.startsWith("http")) web else "https://$web").toUri()))
                })
            }
            add(InfoOption(DR.drawable.ic_map, context.getString(UiR.string.place_info_maps_app)) {
                open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.geoUri(position, name).toUri()), chooser = true, excludeSelf = true)
            })
            add(InfoOption(DR.drawable.ic_open_in_new, context.getString(UiR.string.place_info_google)) {
                open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.googleMaps(position, name, address).toUri()))
            })
            point.osmRef?.let { ref ->
                add(InfoOption(DR.drawable.ic_info, context.getString(UiR.string.place_info_osm)) {
                    open(context, Intent(Intent.ACTION_VIEW, PlaceLinks.openStreetMap(position, ref).toUri()))
                })
            }
            PlaceLinks.searchText(name, address)?.let { query ->
                add(InfoOption(DR.drawable.ic_search, context.getString(UiR.string.place_info_web)) { webSearch(context, query) })
            }
            add(InfoOption(DR.drawable.ic_share, context.getString(UiR.string.place_info_share)) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, PlaceLinks.shareText(position, name))
                }
                open(context, send, chooser = true)
            })
        }
        activity.showComposeSheet { dismiss ->
            PlaceInfo(
                name = name.ifEmpty { context.getString(UiR.string.map_point) },
                summary = details?.let { summary(context, it) }.orEmpty(),
                options = options.map { option ->
                    option.copy(
                        action = {
                            dismiss()
                            option.action()
                        },
                    )
                },
            )
        }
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
            Toast.makeText(context, UiR.string.place_info_no_app, Toast.LENGTH_SHORT).show()
        }
    }
}
