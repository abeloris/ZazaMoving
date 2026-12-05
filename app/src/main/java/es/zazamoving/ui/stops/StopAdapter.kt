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

/** Lista de paradas, compartida por "Cerca", "Favoritos" y la elección del widget (sin estrella: [onFavourite] null). */
class StopAdapter(
    private val onClick: (StopItem) -> Unit,
    private val onFavourite: ((StopItem) -> Unit)? = null,
) : ListAdapter<StopItem, StopAdapter.Holder>(Diff) {

    class Holder(val binding: ItemStopBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemStopBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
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
            favourite.contentDescription = context.getString(
                if (item.favourite) R.string.favourite_remove else R.string.favourite_add,
            )
            favourite.setOnClickListener { onFavourite?.invoke(item) }
            root.setOnClickListener { onClick(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<StopItem>() {
        override fun areItemsTheSame(oldItem: StopItem, newItem: StopItem) = oldItem.stop.key == newItem.stop.key
        override fun areContentsTheSame(oldItem: StopItem, newItem: StopItem) = oldItem == newItem
    }
}
