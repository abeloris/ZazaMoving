package es.zazamoving.ui.stops

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import es.zazamoving.R
import es.zazamoving.core.transport.BiziAvailability
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.TramStop
import es.zazamoving.databinding.ItemStopBinding
import es.zazamoving.ui.StopItem
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MR

/**
 * Lista de paradas, compartida por "Cerca", "Favoritos" y la elección del
 * widget (sin estrella: [onFavourite] null). Las filas van juntas en una
 * tarjeta (Material 3 Expressive), como las ubicaciones de Favoritos.
 */
class StopAdapter(
    private val onClick: (StopItem) -> Unit,
    private val onFavourite: ((StopItem) -> Unit)? = null,
) : ListAdapter<StopItem, StopAdapter.Holder>(Diff) {

    class Holder(val binding: ItemStopBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemStopBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == SHAPE }) shape(holder, position) else onBindViewHolder(holder, position)
    }

    /** Las esquinas dependen de los vecinos: al cambiar la lista se repintan (sin rehacer las filas). */
    override fun onCurrentListChanged(previousList: MutableList<StopItem>, currentList: MutableList<StopItem>) {
        if (currentList.isNotEmpty()) notifyItemRangeChanged(0, currentList.size, SHAPE)
    }

    private fun shape(holder: Holder, position: Int) {
        val view = holder.itemView
        val first = position == 0
        val last = position == itemCount - 1
        view.background = view.groupedBackground(first, last, outer = CARD_CORNER, inner = ROW_CORNER, MR.attr.colorSurfaceContainer)
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val side = view.context.dp(16f)
        params.setMargins(side, if (first) 0 else view.context.dp(ROW_GAP), side, 0)
        view.layoutParams = params
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        shape(holder, position)
        val item = getItem(position)
        val context = holder.itemView.context
        val stop = item.stop
        with(holder.binding) {
            val tint = if (stop is BiziStation) {
                ModeStyle.availability(if (item.riding) BiziAvailability.forDocks(stop) else BiziAvailability.forBikes(stop))
            } else {
                ModeStyle.color(stop.mode)
            }
            modeBadge.setImageResource(ModeStyle.icon(stop.mode))
            val badgeColor = ContextCompat.getColor(context, tint)
            modeBadge.backgroundTintList = ColorStateList.valueOf(badgeColor)
            modeBadge.imageTintList = ColorStateList.valueOf(Color.WHITE)
            modeBadge.contentDescription = context.getString(ModeStyle.label(stop.mode))
            title.text = stop.name
            val next = item.next
            subtitle.text = if (stop is BiziStation && item.riding && stop.inService) {
                Texts.biziCounts(context, stop, docksFirst = true)
            } else if (stop is TramStop && next != null) {
                Texts.tramWithTimes(context, stop, next)
            } else {
                Texts.summary(context, stop)
            }
            distance.text = Texts.distance(context, item.distanceMeters).orEmpty()
            favourite.isVisible = onFavourite != null
            favourite.setImageResource(if (item.favourite) R.drawable.ic_star else R.drawable.ic_star_border)
            favourite.imageTintList = ColorStateList.valueOf(
                MaterialColors.getColor(favourite, if (item.favourite) androidx.appcompat.R.attr.colorPrimary else MR.attr.colorOnSurfaceVariant),
            )
            favourite.contentDescription = context.getString(
                if (item.favourite) R.string.favourite_remove else R.string.favourite_add,
            )
            favourite.setOnClickListener { onFavourite?.invoke(item) }
            root.setOnClickListener { onClick(item) }
        }
    }

    private companion object {
        const val SHAPE = "shape"
        const val CARD_CORNER = 20f
        const val ROW_CORNER = 4f
        const val ROW_GAP = 2f
    }

    private object Diff : DiffUtil.ItemCallback<StopItem>() {
        override fun areItemsTheSame(oldItem: StopItem, newItem: StopItem) = oldItem.stop.key == newItem.stop.key
        override fun areContentsTheSame(oldItem: StopItem, newItem: StopItem) = oldItem == newItem
    }
}
