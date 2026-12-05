package es.zazamoving.ui.map

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import es.zazamoving.R
import es.zazamoving.core.places.PlaceListRow
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.databinding.ItemPlacePickBinding
import es.zazamoving.databinding.ItemPlacePickFolderBinding
import es.zazamoving.ui.places.PlaceIcon

/** Filas de la lista de ubicaciones del mapa: carpetas plegables y sitios. */
class PlacePickAdapter(
    private val folderIcon: (String) -> Int,
    private val onPlace: (SavedPlace) -> Unit,
    private val onFolder: (String) -> Unit,
) : ListAdapter<PlaceListRow, RecyclerView.ViewHolder>(Diff) {

    private class FolderHolder(val binding: ItemPlacePickFolderBinding) : RecyclerView.ViewHolder(binding.root)
    private class PlaceHolder(val binding: ItemPlacePickBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int) = if (getItem(position) is PlaceListRow.Folder) TYPE_FOLDER else TYPE_PLACE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_FOLDER) {
            FolderHolder(ItemPlacePickFolderBinding.inflate(inflater, parent, false))
        } else {
            PlaceHolder(ItemPlacePickBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is PlaceListRow.Folder -> with((holder as FolderHolder).binding) {
                icon.setImageResource(folderIcon(row.name))
                name.text = row.name
                count.text = String.format(java.util.Locale.getDefault(), "%d", row.count)
                chevron.setImageResource(if (row.open) R.drawable.ic_expand_less else R.drawable.ic_expand_more)
                root.contentDescription = root.context.resources.getQuantityString(R.plurals.places_folder_toggle, row.count, row.name, row.count)
                root.setOnClickListener { onFolder(row.name) }
            }
            is PlaceListRow.Place -> with((holder as PlaceHolder).binding) {
                icon.setImageResource(PlaceIcon.of(row.place.icon).drawable)
                name.text = row.place.name
                folder.text = row.folder
                folder.isVisible = row.folder.isNotEmpty()
                root.setOnClickListener { onPlace(row.place) }
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<PlaceListRow>() {
        override fun areItemsTheSame(old: PlaceListRow, new: PlaceListRow) = when {
            old is PlaceListRow.Folder && new is PlaceListRow.Folder -> old.name == new.name
            old is PlaceListRow.Place && new is PlaceListRow.Place -> old.place.id == new.place.id
            else -> false
        }

        override fun areContentsTheSame(old: PlaceListRow, new: PlaceListRow) = when {
            old is PlaceListRow.Folder && new is PlaceListRow.Folder -> old == new
            old is PlaceListRow.Place && new is PlaceListRow.Place -> old == new
            else -> false
        }
    }

    private companion object {
        const val TYPE_FOLDER = 0
        const val TYPE_PLACE = 1
    }
}
