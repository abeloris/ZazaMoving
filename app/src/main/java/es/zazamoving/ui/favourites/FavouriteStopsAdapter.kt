package es.zazamoving.ui.favourites

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import es.zazamoving.R
import es.zazamoving.core.DataError
import es.zazamoving.core.transport.BiziStation
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.TramStop
import es.zazamoving.databinding.ItemFavouriteArrivalBinding
import es.zazamoving.databinding.ItemFavouriteStopBinding
import es.zazamoving.ui.StopItem
import es.zazamoving.ui.common.ModeStyle
import es.zazamoving.ui.common.Texts
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import java.text.NumberFormat
import com.google.android.material.R as MR

/** Una favorita con lo que se sabe en directo de ella (los buses; tranvía y Bizi vienen en [item]). */
data class FavouriteCard(val item: StopItem, val live: FavouritesBoardViewModel.Live?)

/**
 * Paradas favoritas como panel de llegadas: próximos buses o tranvías, o bicis y
 * anclajes. Se reordenan arrastrando; al soltar, [onReordered] recibe el orden.
 */
class FavouriteStopsAdapter(
    private val onOpen: (StopItem) -> Unit,
    private val onMore: (StopItem, View) -> Unit,
    private val onReordered: (List<String>) -> Unit,
) : RecyclerView.Adapter<FavouriteStopsAdapter.Holder>() {

    init {
        setHasStableIds(true)
    }

    class Holder(val binding: ItemFavouriteStopBinding) : RecyclerView.ViewHolder(binding.root)

    private var cards: List<FavouriteCard> = emptyList()
    private var pending: List<FavouriteCard>? = null
    private var dragging = false

    /** Datos nuevos; si se está arrastrando, se enseñan al soltar. */
    fun submit(newCards: List<FavouriteCard>) {
        if (dragging) {
            pending = newCards
            return
        }
        val old = cards
        cards = newCards
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newCards.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o].item.stop.key == newCards[n].item.stop.key
            override fun areContentsTheSame(o: Int, n: Int) = old[o] == newCards[n] && (o == 0) == (n == 0)
        }).dispatchUpdatesTo(this)
    }

    override fun getItemCount() = cards.size

    override fun getItemId(position: Int) = cards[position].item.stop.key.encode().hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemFavouriteStopBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val card = cards[position]
        val item = card.item
        val stop = item.stop
        val context = holder.itemView.context
        val view = holder.itemView
        // Cada favorita, su propia tarjeta, separadas por un hueco.
        view.background = view.groupedBackground(true, true, outer = CORNER, inner = CORNER, MR.attr.colorSurfaceContainer)
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.setMargins(context.dp(16f), if (position == 0) 0 else context.dp(GAP), context.dp(16f), 0)
            view.layoutParams = it
        }
        with(holder.binding) {
            ModeStyle.paintBadge(modeBadge, stop, item.riding)
            val modeColor = ContextCompat.getColor(context, ModeStyle.color(stop.mode))
            title.text = stop.name
            subtitle.text = when (stop) {
                is BusStop -> context.getString(R.string.favourite_bus_post, stop.number)
                is TramStop -> Texts.tram(context, stop)
                is BiziStation -> context.getString(R.string.bizi_station_number, stop.number ?: "–")
            }
            distance.text = Texts.distance(context, item.distanceMeters).orEmpty()
            distance.isVisible = distance.text.isNotEmpty()
            more.setOnClickListener { onMore(item, it) }
            root.setOnClickListener { onOpen(item) }

            // Bizi: bicis y anclajes en grande.
            bizi.isVisible = stop is BiziStation && stop.inService
            if (stop is BiziStation) {
                val number = NumberFormat.getIntegerInstance()
                bikes.text = number.format(stop.bikesAvailable)
                docks.text = number.format(stop.docksAvailable)
            }

            // Bus y tranvía: las próximas llegadas.
            val live = when (stop) {
                is BusStop -> card.live?.arrivals
                is TramStop -> item.next
                else -> null
            }
            val next = live?.sorted().orEmpty().take(MAX_ARRIVALS)
            arrivals.isVisible = next.isNotEmpty()
            while (arrivals.childCount > next.size) arrivals.removeViewAt(arrivals.childCount - 1)
            next.forEachIndexed { index, arrival ->
                val row = arrivals.getChildAt(index)?.let { ItemFavouriteArrivalBinding.bind(it) }
                    ?: ItemFavouriteArrivalBinding.inflate(LayoutInflater.from(context), arrivals, true)
                row.line.text = arrival.line
                row.line.backgroundTintList = ColorStateList.valueOf(modeColor)
                row.destination.text = arrival.destination
                row.time.text = Texts.estimate(context, arrival.estimate)
            }

            // Si no hay nada que enseñar, una línea que diga por qué.
            val error = card.live?.error
            note.text = when {
                stop is BiziStation && !stop.inService -> context.getString(R.string.bizi_out_of_service)
                stop is BiziStation -> null
                stop is BusStop && stop.isRural -> context.getString(R.string.favourite_no_live)
                next.isNotEmpty() && live?.source?.isSchedule == true -> context.getString(R.string.tram_schedule_note)
                next.isNotEmpty() -> null
                error is DataError.NoLiveTimes -> context.getString(R.string.favourite_no_times)
                error != null -> Texts.shortError(context, error)
                stop is BusStop && (card.live == null || card.live.loading) -> context.getString(R.string.favourite_loading)
                live != null -> context.getString(R.string.arrivals_empty)
                stop is TramStop -> context.getString(R.string.favourite_loading)
                else -> null
            }
            note.isVisible = note.text.isNotEmpty()
        }
    }

    /** Engancha el arrastre a [list]; sólo mueve tarjetas de este adaptador (la lista es un ConcatAdapter). */
    fun attachDrag(list: RecyclerView) {
        val area = DragArea(this, list, { cards.lastIndex }, { dragging })
        list.addItemDecoration(area)
        ItemTouchHelper(object : ItemTouchHelper.Callback() {
            private fun mine(holder: RecyclerView.ViewHolder) =
                holder.bindingAdapter === this@FavouriteStopsAdapter && holder.bindingAdapterPosition in cards.indices

            override fun getMovementFlags(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder): Int =
                if (mine(holder) && cards.size > 1) makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) else 0

            override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = mine(target)

            override fun onMove(recyclerView: RecyclerView, source: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = source.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from !in cards.indices || to !in cards.indices) return false
                cards = cards.toMutableList().apply { add(to, removeAt(from)) }
                notifyItemMoved(from, to)
                return true
            }

            override fun onChildDraw(
                canvas: Canvas,
                recyclerView: RecyclerView,
                holder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean,
            ) {
                val y = if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && mine(holder)) area.clamp(recyclerView, holder, dY) else dY
                super.onChildDraw(canvas, recyclerView, holder, dX, y, actionState, isCurrentlyActive)
            }

            override fun onSelectedChanged(holder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(holder, actionState)
                if (actionState != ItemTouchHelper.ACTION_STATE_DRAG || holder == null || !mine(holder)) return
                holder.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                dragging = true
                list.invalidate()
            }

            override fun clearView(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, holder)
                if (!dragging) return
                dragging = false
                val order = cards.map { it.item.stop.key.encode() }
                onReordered(order)
                // Lo que llegó mientras se arrastraba, ya en el orden nuevo (lo pone quien llama).
                pending?.let { next ->
                    pending = null
                    submit(next.sortedBy { card -> order.indexOf(card.item.stop.key.encode()).let { if (it < 0) Int.MAX_VALUE else it } })
                }
                // Los márgenes dependen de la posición: se repintan todas.
                notifyItemRangeChanged(0, cards.size)
                recyclerView.invalidate()
            }

            override fun isLongPressDragEnabled() = true
            override fun isItemViewSwipeEnabled() = false
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        }).attachToRecyclerView(list)
    }

    private companion object {
        const val CORNER = 24f
        const val GAP = 10f
        const val MAX_ARRIVALS = 3
    }
}
