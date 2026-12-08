package es.zazamoving.ui.favourites

import android.graphics.Canvas
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import es.zazamoving.R
import es.zazamoving.core.places.PlaceEdits
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.PlaceListRow
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.search.TextNormalizer
import es.zazamoving.databinding.ItemEmptyTileBinding
import es.zazamoving.databinding.ItemFavouritesSearchBinding
import es.zazamoving.databinding.ItemPlaceBinding
import es.zazamoving.databinding.ItemPlaceEmptyFolderBinding
import es.zazamoving.databinding.ItemPlaceFolderBinding
import es.zazamoving.databinding.ItemPlaceNewFolderBinding
import es.zazamoving.databinding.ItemSectionHeaderBinding
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import es.zazamoving.ui.places.PlaceIcon
import com.google.android.material.R as MR

/**
 * Título de sección, con un botón opcional a la derecha ("Añadir") y otro
 * opcional sólo con icono a su lado ([secondaryIcon], descrito por [secondaryLabel]).
 */
class SectionHeaderAdapter(
    title: String,
    action: String? = null,
    @androidx.annotation.DrawableRes private val actionIcon: Int = R.drawable.ic_add,
    @androidx.annotation.DrawableRes private val secondaryIcon: Int? = null,
    private val secondaryLabel: String? = null,
    private val onSecondary: (View) -> Unit = {},
    private val onAction: () -> Unit = {},
) : RecyclerView.Adapter<SectionHeaderAdapter.Holder>() {

    class Holder(val binding: ItemSectionHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    var title: String = title
        set(value) {
            if (field == value) return
            field = value
            notifyItemChanged(0)
        }

    /** Texto del botón (null = sin botón); se puede cambiar (p. ej. el orden elegido). */
    var action: String? = action
        set(value) {
            if (field == value) return
            field = value
            notifyItemChanged(0)
        }

    /** Lo que lee TalkBack en el botón, si no basta su texto. */
    var actionDescription: String? = null

    override fun getItemCount() = 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemSectionHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.binding.title.text = title
        holder.binding.action.isVisible = action != null
        holder.binding.action.text = action
        holder.binding.action.setIconResource(actionIcon)
        holder.binding.action.contentDescription = actionDescription
        holder.binding.action.setOnClickListener { onAction() }
        holder.binding.secondary.isVisible = secondaryIcon != null
        secondaryIcon?.let { holder.binding.secondary.setIconResource(it) }
        holder.binding.secondary.contentDescription = secondaryLabel
        androidx.appcompat.widget.TooltipCompat.setTooltipText(holder.binding.secondary, secondaryLabel)
        holder.binding.secondary.setOnClickListener { onSecondary(it) }
    }
}

/**
 * El buscador, como primera fila de la lista (se desplaza con ella). Sólo
 * ocupa sitio cuando [visible]; el texto se conserva aunque se oculte.
 */
class SearchFieldAdapter(private val onQuery: (String) -> Unit) : RecyclerView.Adapter<SearchFieldAdapter.Holder>() {

    class Holder(val binding: ItemFavouritesSearchBinding) : RecyclerView.ViewHolder(binding.root)

    var visible = false
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
            // Si se oculta con texto, deja de filtrar.
            if (!value && text.isNotEmpty()) {
                text = ""
                onQuery("")
            }
        }

    private var text = ""

    override fun getItemCount() = if (visible) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemFavouritesSearchBinding.inflate(LayoutInflater.from(parent.context), parent, false)).also { holder ->
            holder.binding.search.doAfterTextChanged {
                text = it?.toString().orEmpty()
                onQuery(text)
            }
        }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        if (holder.binding.search.text?.toString() != text) holder.binding.search.setText(text)
    }
}

/** Un aviso (p. ej. "aún no hay…"), en una casilla con [icon], que sólo ocupa sitio cuando [visible]. */
class MessageAdapter(
    private val text: String,
    @androidx.annotation.DrawableRes private val icon: Int,
) : RecyclerView.Adapter<MessageAdapter.Holder>() {

    class Holder(val binding: ItemEmptyTileBinding) : RecyclerView.ViewHolder(binding.root)

    var visible = false
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    override fun getItemCount() = if (visible) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemEmptyTileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.binding.message.text = text
        holder.binding.icon.setImageResource(icon)
    }
}

/** Una fila de la lista de ubicaciones. */
sealed interface PlaceRow {
    /** Clave estable de la fila: la animación de arrastre la necesita. */
    val key: String

    /** [folder]: la carpeta, sólo en los resultados de búsqueda. */
    data class Place(val place: SavedPlace, val folder: String = "") : PlaceRow {
        override val key get() = "p:" + place.id
    }

    data class Folder(val name: String, val icon: String, val count: Int, val expanded: Boolean) : PlaceRow {
        override val key get() = "f:$name"
    }

    /** Hueco de una carpeta vacía, para poder soltar ahí. */
    data class EmptyFolder(val folder: String) : PlaceRow {
        override val key get() = "e:$folder"
    }

    data object NewFolder : PlaceRow {
        override val key get() = "new"
    }
}

/**
 * Ubicaciones guardadas: una tarjeta con las sueltas y otra por carpeta (su cabecera
 * se pliega al tocarla). Arrastrando, una ubicación cae en la carpeta bajo la que se
 * suelta; al coger una carpeta se pliegan todas y sólo se mueve entre carpetas.
 */
class PlacesAdapter(
    private val onOpen: (SavedPlace) -> Unit,
    private val onDirections: (SavedPlace) -> Unit,
    private val onEdit: (SavedPlace) -> Unit,
    private val onDelete: (SavedPlace) -> Unit,
    private val onFolderMenu: (folder: PlaceRow.Folder, anchor: View) -> Unit,
    private val onNewFolder: () -> Unit,
    /** Tras soltar una ubicación: todos los ids en orden con su carpeta. */
    private val onPlacesMoved: (List<Pair<String, String>>) -> Unit,
    /** Tras soltar una carpeta: los nombres de las carpetas en orden. */
    private val onFoldersMoved: (List<String>) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    init {
        setHasStableIds(true)
    }

    class PlaceHolder(val binding: ItemPlaceBinding) : RecyclerView.ViewHolder(binding.root)
    class FolderHolder(val binding: ItemPlaceFolderBinding) : RecyclerView.ViewHolder(binding.root)
    class EmptyHolder(val binding: ItemPlaceEmptyFolderBinding) : RecyclerView.ViewHolder(binding.root)
    class NewFolderHolder(val binding: ItemPlaceNewFolderBinding) : RecyclerView.ViewHolder(binding.root)

    private var places: List<SavedPlace> = emptyList()
    private var folders: List<PlaceFolder> = emptyList()
    /**
     * Carpetas que el usuario ha abierto o cerrado respecto a como salen al
     * principio: abiertas con pocas ubicaciones, cerradas con muchas.
     */
    private val toggled = mutableSetOf<String>()

    /** Texto buscado: con texto, sólo los sitios que coinciden, en una lista y sin arrastre. */
    var query: String = ""
        set(value) {
            if (field == value) return
            field = value
            if (dragging == null) render()
        }

    private val searching get() = TextNormalizer.normalize(query).isNotEmpty()
    private var rows: List<PlaceRow> = emptyList()
    private var dragging: PlaceRow? = null

    /** Datos nuevos; si se está arrastrando, se enseñan al soltar. */
    fun submit(newPlaces: List<SavedPlace>, newFolders: List<PlaceFolder>) {
        places = newPlaces
        folders = newFolders
        if (dragging == null) render()
    }

    /** Las filas que tocan según los datos, las carpetas plegadas y si se arrastra una carpeta. */
    private fun build(): List<PlaceRow> = buildList {
        if (searching) {
            PlaceList.rows(places, folders.map { it.name }, emptySet(), query).forEach { row ->
                if (row is PlaceListRow.Place) add(PlaceRow.Place(row.place, row.folder))
            }
            return@buildList
        }
        val openByDefault = places.size < PlaceList.COLLAPSE_FROM
        val allCollapsed = dragging is PlaceRow.Folder
        places.filter { it.folder.isEmpty() }.forEach { add(PlaceRow.Place(it)) }
        folders.forEach { folder ->
            val inside = places.filter { it.folder == folder.name }
            val expanded = !allCollapsed && (openByDefault != (folder.name in toggled))
            add(PlaceRow.Folder(folder.name, folder.icon, inside.size, expanded))
            if (expanded) {
                if (inside.isEmpty()) add(PlaceRow.EmptyFolder(folder.name))
                inside.forEach { add(PlaceRow.Place(it)) }
            }
        }
        add(PlaceRow.NewFolder)
    }

    /** Si al buscar no sale nada (para enseñar el aviso). */
    val isEmptySearch get() = searching && rows.isEmpty()

    private fun render() {
        val old = rows
        val new = build()
        rows = new
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = new.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o].key == new[n].key
            override fun areContentsTheSame(o: Int, n: Int) = old[o] == new[n]
        }).dispatchUpdatesTo(this)
        refreshShapes()
    }

    /** Las esquinas dependen de los vecinos: tras cualquier cambio se repintan todas (sin rehacer las filas). */
    private fun refreshShapes() = notifyItemRangeChanged(0, rows.size, SHAPE)

    override fun getItemCount() = rows.size

    override fun getItemId(position: Int) = rows[position].key.hashCode().toLong()

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is PlaceRow.Place -> TYPE_PLACE
        is PlaceRow.Folder -> TYPE_FOLDER
        is PlaceRow.EmptyFolder -> TYPE_EMPTY
        PlaceRow.NewFolder -> TYPE_NEW_FOLDER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_FOLDER -> FolderHolder(ItemPlaceFolderBinding.inflate(inflater, parent, false))
            TYPE_EMPTY -> EmptyHolder(ItemPlaceEmptyFolderBinding.inflate(inflater, parent, false))
            TYPE_NEW_FOLDER -> NewFolderHolder(ItemPlaceNewFolderBinding.inflate(inflater, parent, false))
            else -> PlaceHolder(ItemPlaceBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == SHAPE }) {
            shape(holder.itemView, position)
        } else {
            onBindViewHolder(holder, position)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is PlaceRow.Place -> bindPlace(holder as PlaceHolder, row.place, row.folder)
            is PlaceRow.Folder -> bindFolder(holder as FolderHolder, row)
            is PlaceRow.EmptyFolder -> Unit
            PlaceRow.NewFolder -> with((holder as NewFolderHolder).binding) {
                button.setOnClickListener { onNewFolder() }
                // Cómo ordenar, sólo cuando hay algo que ordenar.
                hint.isVisible = places.size >= 2
            }
        }
        shape(holder.itemView, position)
    }

    private fun bindFolder(holder: FolderHolder, row: PlaceRow.Folder) {
        val context = holder.itemView.context
        with(holder.binding) {
            name.text = row.name
            count.text = context.resources.getQuantityString(R.plurals.folder_places, row.count, row.count)
            icon.setImageResource(PlaceIcon.folderDrawable(row.icon))
            chevron.animate().rotation(if (row.expanded) 180f else 0f).setDuration(200).start()
            root.contentDescription = context.getString(if (row.expanded) R.string.folder_collapse else R.string.folder_expand, row.name)
            root.setOnClickListener { toggle(row.name) }
            more.setOnClickListener { onFolderMenu(row, more) }
        }
    }

    private fun toggle(folder: String) {
        if (!toggled.add(folder)) toggled.remove(folder)
        render()
    }

    private fun bindPlace(holder: PlaceHolder, place: SavedPlace, folder: String) {
        with(holder.binding) {
            name.text = place.name
            // Al buscar, también la carpeta en la que está.
            detail.text = listOf(folder, place.address).filter { it.isNotEmpty() }.joinToString(" · ")
            detail.isVisible = detail.text.isNotEmpty()
            icon.setImageResource(PlaceIcon.of(place.icon).drawable)
            root.setOnClickListener { onOpen(place) }
            directions.setOnClickListener { onDirections(place) }
            directions.contentDescription = root.context.getString(R.string.place_directions, place.name)
            more.setOnClickListener { view ->
                PopupMenu(view.context, view, Gravity.END).apply {
                    menuInflater.inflate(R.menu.place_actions, menu)
                    setOnMenuItemClickListener {
                        if (it.itemId == R.id.place_delete) onDelete(place) else onEdit(place)
                        true
                    }
                }.show()
            }
        }
    }

    /** Grupo de cada fila: "" las sueltas, el nombre de la carpeta las de dentro (y su cabecera). */
    private fun groupOf(position: Int): String = when (val row = rows[position]) {
        is PlaceRow.Folder -> row.name
        is PlaceRow.EmptyFolder -> row.folder
        PlaceRow.NewFolder -> NEW_GROUP
        is PlaceRow.Place -> (position downTo 0).firstNotNullOfOrNull { (rows[it] as? PlaceRow.Folder)?.name } ?: ""
    }

    /**
     * Fondo de tarjeta: esquinas redondeadas arriba en la primera fila del grupo
     * y abajo en la última. Entre filas de un grupo, 2 dp de separación (hace de
     * raya); entre grupos, 12 dp. Sólo márgenes y fondo: nada que se descoloque al arrastrar.
     */
    private fun shape(view: View, position: Int) {
        if (position !in rows.indices) return
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val context = view.context
        if (rows[position] == PlaceRow.NewFolder) {
            view.background = null
            params.setMargins(0, context.dp(8f), 0, 0)
        } else {
            val group = groupOf(position)
            val first = position == 0 || groupOf(position - 1) != group
            val last = position == rows.lastIndex || groupOf(position + 1) != group
            view.background = view.groupedBackground(first, last, outer = 20f, inner = 4f, MR.attr.colorSurfaceContainer)
            val top = when {
                !first -> context.dp(2f).coerceAtLeast(1)
                position == 0 -> 0
                else -> context.dp(12f)
            }
            params.setMargins(context.dp(16f), top, context.dp(16f), 0)
        }
        view.layoutParams = params
    }

    /** Engancha el arrastre a [list]; sólo mueve filas de este adaptador (la lista es un ConcatAdapter). */
    fun attachDrag(list: RecyclerView) {
        val area = DragArea(this, list, { rows.indexOfLast { it != PlaceRow.NewFolder } }, { dragging != null })
        list.addItemDecoration(area)
        ItemTouchHelper(object : ItemTouchHelper.Callback() {
            private fun mine(holder: RecyclerView.ViewHolder) =
                holder.bindingAdapter === this@PlacesAdapter && holder.bindingAdapterPosition in rows.indices

            override fun getMovementFlags(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder): Int {
                if (!mine(holder) || searching) return 0
                val row = rows[holder.bindingAdapterPosition]
                if (row !is PlaceRow.Place && row !is PlaceRow.Folder) return 0
                return makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
            }

            override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                if (!mine(target)) return false
                val row = rows[target.bindingAdapterPosition]
                return when (dragging) {
                    // Una carpeta sólo se cambia de sitio con otras carpetas.
                    is PlaceRow.Folder -> row is PlaceRow.Folder
                    else -> row !is PlaceRow.NewFolder && !(target.bindingAdapterPosition == 0 && row is PlaceRow.Folder)
                }
            }

            override fun onMove(recyclerView: RecyclerView, source: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = source.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from !in rows.indices || to !in rows.indices) return false
                rows = rows.toMutableList().apply { add(to, removeAt(from)) }
                notifyItemMoved(from, to)
                return true
            }

            /**
             * La fila arrastrada no sale de la zona de las ubicaciones: el
             * desplazamiento se frena en el borde de arriba de la primera y en
             * el de abajo de la última. (Soltar fuera ya lo impide canDropOver.)
             */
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
                val row = rows[holder.bindingAdapterPosition]
                dragging = row
                // Al coger una carpeta se pliegan todas (con animación) para moverla entre carpetas.
                if (row is PlaceRow.Folder) list.post { if (dragging is PlaceRow.Folder) render() }
            }

            override fun clearView(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, holder)
                val dropped = dragging ?: return
                if (dropped is PlaceRow.Folder) {
                    val names = rows.filterIsInstance<PlaceRow.Folder>().map { it.name }
                    folders = PlaceEdits.orderFolders(folders, names)
                    dragging = null
                    onFoldersMoved(names)
                } else {
                    var folder = ""
                    val order = rows.mapNotNull { row ->
                        when (row) {
                            is PlaceRow.Folder -> { folder = row.name; null }
                            is PlaceRow.Place -> row.place.id to folder
                            else -> null
                        }
                    }
                    places = PlaceEdits.reorder(places, order)
                    dragging = null
                    onPlacesMoved(order)
                }
                // Se rehace la lista con lo que ha quedado: las carpetas se reabren y los contadores cuadran.
                render()
                // Sin arrastre, fuera el marco.
                recyclerView.invalidate()
            }

            override fun isLongPressDragEnabled() = true
            override fun isItemViewSwipeEnabled() = false
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        }).attachToRecyclerView(list)
    }

    private companion object {
        const val TYPE_PLACE = 0
        const val TYPE_FOLDER = 1
        const val TYPE_EMPTY = 2
        const val TYPE_NEW_FOLDER = 3
        const val SHAPE = "shape"
        const val NEW_GROUP = "\u0000new"
    }
}
