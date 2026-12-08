package es.zazamoving.ui.alerts

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.databinding.ItemAlertBinding
import es.zazamoving.databinding.ItemAlertsHeaderBinding
import es.zazamoving.databinding.ItemMessageBinding
import es.zazamoving.databinding.ItemScreenTitleBinding
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import com.google.android.material.R as MR

/** Una fila de la pestaña Avisos. Las de un mismo [group] forman una tarjeta. */
sealed interface AlertRow {
    val key: String
    val group: AlertSource?

    data class Title(val text: String) : AlertRow {
        override val key get() = "title"
        override val group: AlertSource? get() = null
    }

    data class Header(val source: AlertSource, val title: String, val status: String) : AlertRow {
        override val key get() = "h:$source"
        override val group: AlertSource? get() = null
    }

    /** Un aviso, ya convertido en textos (ver [AlertViews.Card]). */
    data class Item(val card: AlertViews.Card) : AlertRow {
        override val key get() = "a:" + card.id
        override val group: AlertSource get() = card.source
    }

    data class Message(val source: AlertSource, val text: String) : AlertRow {
        override val key get() = "m:$source"
        override val group: AlertSource get() = source
    }
}

class AlertsAdapter(
    private val onOpen: (alertId: String) -> Unit,
) : ListAdapter<AlertRow, RecyclerView.ViewHolder>(Diff) {

    private class Holder<B : androidx.viewbinding.ViewBinding>(val binding: B) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is AlertRow.Title -> TYPE_TITLE
        is AlertRow.Header -> TYPE_HEADER
        is AlertRow.Item -> TYPE_ITEM
        is AlertRow.Message -> TYPE_MESSAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_TITLE -> Holder(ItemScreenTitleBinding.inflate(inflater, parent, false))
            TYPE_HEADER -> Holder(ItemAlertsHeaderBinding.inflate(inflater, parent, false))
            TYPE_ITEM -> Holder(ItemAlertBinding.inflate(inflater, parent, false))
            else -> Holder(ItemMessageBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val binding = (holder as Holder<*>).binding
        when (val row = getItem(position)) {
            is AlertRow.Title -> (binding as ItemScreenTitleBinding).title.text = row.text
            is AlertRow.Header -> {
                binding as ItemAlertsHeaderBinding
                binding.title.text = row.title
                binding.status.text = row.status
                binding.status.isVisible = row.status.isNotEmpty()
                binding.icon.setImageResource(AlertViews.icon(row.source))
                binding.icon.imageTintList = android.content.res.ColorStateList.valueOf(
                    androidx.core.content.ContextCompat.getColor(binding.root.context, AlertViews.color(row.source)),
                )
            }
            is AlertRow.Item -> {
                binding as ItemAlertBinding
                AlertViews.bind(binding, row.card)
                binding.root.setOnClickListener { onOpen(row.card.id) }
            }
            is AlertRow.Message -> {
                binding as ItemMessageBinding
                binding.message.text = row.text
                binding.message.setTextColor(MaterialColors.getColor(binding.root, MR.attr.colorOnSurfaceVariant))
                binding.root.isClickable = false
            }
        }
        shape(holder.itemView, position)
    }

    /**
     * Tarjeta por fuente: esquinas redondas arriba y abajo, 2 dp entre filas
     * (como en Cerca y Favoritos). Fondo y márgenes sólo se tocan si cambia la forma:
     * hacerlo en cada pintado obliga a medir la fila otra vez.
     */
    private fun shape(view: View, position: Int) {
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val group = getItem(position).group
        val first = group != null && (position == 0 || getItem(position - 1).group != group)
        val last = group != null && (position == itemCount - 1 || getItem(position + 1).group != group)
        val shape = when {
            group == null -> 0
            else -> 1 + (if (first) 2 else 0) + (if (last) 4 else 0)
        }
        if (view.getTag(R.id.tag_shape) == shape) return
        view.setTag(R.id.tag_shape, shape)
        val context = view.context
        if (group == null) {
            view.background = null
            params.setMargins(0, 0, 0, 0)
        } else {
            view.background = view.groupedBackground(first, last, outer = 20f, inner = 4f, MR.attr.colorSurfaceContainer)
            params.setMargins(context.dp(16f), if (first) 0 else context.dp(2f).coerceAtLeast(1), context.dp(16f), 0)
        }
        view.layoutParams = params
    }

    private object Diff : DiffUtil.ItemCallback<AlertRow>() {
        override fun areItemsTheSame(oldItem: AlertRow, newItem: AlertRow) = oldItem.key == newItem.key
        override fun areContentsTheSame(oldItem: AlertRow, newItem: AlertRow) = oldItem == newItem
    }

    private companion object {
        const val TYPE_TITLE = 0
        const val TYPE_HEADER = 1
        const val TYPE_ITEM = 2
        const val TYPE_MESSAGE = 3
    }
}
