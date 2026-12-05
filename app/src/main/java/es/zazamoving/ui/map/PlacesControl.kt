package es.zazamoving.ui.map

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.color.MaterialColors
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import es.zazamoving.R
import es.zazamoving.core.places.PlaceList
import es.zazamoving.core.places.PlaceListRow
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.places.byFolder
import es.zazamoving.databinding.FragmentMapBinding
import es.zazamoving.databinding.SheetPlacesBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.capHeight
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.places.PlaceIcon
import com.google.android.material.R as MR

/**
 * El botón de marcador del mapa y lo que abre: la lista de ubicaciones
 * guardadas o, con "ubicaciones como botones", una columna de botones (con
 * carpetas) que se pliega y despliega. Vive lo que la vista del mapa.
 */
class PlacesControl(
    private val binding: FragmentMapBinding,
    private val viewModel: MainViewModel,
    private val onPlace: (SavedPlace) -> Unit,
    private val onHint: (String, Int) -> Unit,
    private val onSaveView: () -> Unit,
) {
    private val context = binding.root.context

    var places: List<SavedPlace> = emptyList()
    var asButtons = false
    var collapsed = false

    /** En la pantalla de bloqueo: ni botón ni ubicaciones guardadas a la vista. */
    var hidden = false

    /** Toque en el botón de marcador: en modo botones pliega o despliega; si no, abre la lista. */
    fun onButtonTapped() {
        if (asButtons && places.isNotEmpty()) viewModel.setPlacesCollapsed(!collapsed) else showPicker()
    }

    /** Lo último pintado: sólo se anima cuando el usuario pliega o despliega. */
    private var renderedPlacesShown: Boolean? = null

    /** Carpeta abierta en la columna de botones; null = la vista de arriba (sueltos y carpetas). */
    private var openFolder: String? = null

    /**
     * En modo botones, un botón pequeño por ubicación (mantener pulsado enseña
     * el nombre), encima del botón de marcador, que los pliega y despliega. Si
     * hay más de cinco, la columna se desplaza.
     */
    fun render() {
        binding.places.isVisible = !hidden
        if (hidden) {
            binding.placesButtonsScroll.isVisible = false
            return
        }
        val buttonsMode = asButtons && places.isNotEmpty()
        val show = buttonsMode && !collapsed
        val toggled = renderedPlacesShown != null && renderedPlacesShown != show && buttonsMode
        renderedPlacesShown = show
        if (toggled) {
            // Giro corto del botón de marcador al cambiar de icono.
            binding.places.rotation = if (show) -90f else 90f
            binding.places.animate().rotation(0f).setDuration(ANIMATION_MS).start()
        }
        binding.places.setImageResource(if (show) R.drawable.ic_expand_more else R.drawable.ic_bookmark)
        setPlacesButtonOpen(show || placesSheetOpen)
        binding.places.contentDescription = context.getString(
            when {
                !buttonsMode -> R.string.saved_places
                show -> R.string.places_collapse
                else -> R.string.places_expand
            },
        )
        TooltipCompat.setTooltipText(binding.places, binding.places.contentDescription)
        // Al plegar se vuelve arriba; una carpeta que ya no existe (se vació o renombró) se cierra.
        if (!show || openFolder !in mapFolders()) openFolder = null
        if (!show && toggled) {
            collapsePlaceButtons()
            return
        }
        binding.placesButtonsScroll.isVisible = show
        if (!show) {
            binding.placesButtons.removeAllViews()
            return
        }
        fillPlaceButtons()
        if (toggled) expandPlaceButtons()
    }

    /**
     * Llena la columna. Arriba del todo: los sitios sueltos y un botón de
     * carpeta por cada carpeta. Dentro de una carpeta: sus sitios y, junto al
     * botón de marcador, uno para volver.
     */
    private fun fillPlaceButtons() {
                binding.placesButtons.removeAllViews()
        val density = context.resources.displayMetrics.density
        // Como los demás botones del mapa (48 dp, blancos, con sombra): los sitios con el
        // icono en el color del tema; las carpetas, rellenas del tono secundario para distinguirlas.
        val white = ContextCompat.getColorStateList(context, R.color.map_control)!!
        val accent = ColorStateList.valueOf(MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorPrimary))
        val folderBg = ColorStateList.valueOf(MaterialColors.getColor(binding.root, MR.attr.colorSecondaryContainer))
        val onFolder = ColorStateList.valueOf(MaterialColors.getColor(binding.root, MR.attr.colorOnSecondaryContainer))
        val muted = ColorStateList.valueOf(MaterialColors.getColor(binding.root, MR.attr.colorOnSurfaceVariant))
        fun add(icon: Int, label: String, background: ColorStateList, tint: ColorStateList, onClick: () -> Unit) {
            val fab = FloatingActionButton(context).apply {
                customSize = context.dp(48f)
                setMaxImageSize(context.dp(24f))
                shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(RelativeCornerSize(0.5f)).build()
                compatElevation = 6 * density
                compatPressedTranslationZ = 0f
                setImageResource(icon)
                imageTintList = tint
                backgroundTintList = background
                contentDescription = label
                TooltipCompat.setTooltipText(this, label)
                setOnClickListener { onClick() }
            }
            binding.placesButtons.addView(
                fab,
                ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = (12 * density).toInt() },
            )
        }
        // Con muchas ubicaciones no caben todas como botones: se ponen las primeras
        // y uno de lista que abre la lista (con buscador), en esa carpeta si se está dentro.
        val folder = openFolder
        val entries: List<() -> Unit> = if (folder == null) {
            places.filter { it.folder.isEmpty() }.map { place ->
                { add(PlaceIcon.of(place.icon).drawable, place.name, white, accent) { onPlace(place) } }
            } + mapFolders().map { name ->
                { add(PlaceIcon.folderDrawable(viewModel.folderIcon(name)), name, folderBg, onFolder) { openPlaceFolder(name) } }
            }
        } else {
            places.filter { it.folder == folder }.map { place ->
                { add(PlaceIcon.of(place.icon).drawable, place.name, white, accent) { onPlace(place) } }
            }
        }
        if (entries.size <= MAX_BUTTONS) {
            entries.forEach { it() }
        } else {
            entries.take(MAX_BUTTONS - 1).forEach { it() }
            val total = if (folder == null) places.size else places.count { it.folder == folder }
            add(R.drawable.ic_list, context.getString(R.string.places_show_all, total), folderBg, onFolder) { showPicker(folder) }
        }
        if (folder != null) {
            add(R.drawable.ic_arrow_back, context.getString(R.string.places_folder_back), white, muted) { openPlaceFolder(null) }
        }
        // Hasta cinco botones a la vista; con más, la columna se desplaza.
        val maxHeight = context.dp(5 * 60f)
        binding.placesButtonsScroll.post {
            val scroll = binding.placesButtonsScroll
            val wanted = if (binding.placesButtons.height > maxHeight) maxHeight else ViewGroup.LayoutParams.WRAP_CONTENT
            if (scroll.layoutParams.height != wanted) scroll.layoutParams = scroll.layoutParams.apply { height = wanted }
        }
    }

    /** Carpetas con algún sitio, en el orden de Favoritos (las vacías no se enseñan en el mapa). */
    private fun mapFolders(): List<String> =
        places.byFolder(viewModel.folderNames).map { it.first }.filter { it.isNotEmpty() }

    /** Entra en una carpeta de la columna de botones (o vuelve arriba con null). */
    private fun openPlaceFolder(folder: String?) {
        openFolder = folder
        fillPlaceButtons()
        expandPlaceButtons()
        folder?.let { onHint(it, PlaceIcon.folderDrawable(viewModel.folderIcon(it))) }
    }

    /**
     * Despliegue: cada botón sale del de marcador (de abajo arriba), creciendo y
     * apareciendo, uno tras otro.
     */
    private fun expandPlaceButtons() {
        val column = binding.placesButtons
        val count = column.childCount
        val travel = 24 * context.resources.displayMetrics.density
        for (i in 0 until count) {
            val button = column.getChildAt(i)
            val fromBottom = count - 1 - i
            button.alpha = 0f
            button.scaleX = 0.4f
            button.scaleY = 0.4f
            button.translationY = travel
            button.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setStartDelay(fromBottom * STAGGER_MS)
                .setDuration(ANIMATION_MS)
                .setInterpolator(OvershootInterpolator(1.2f))
                .start()
        }
    }

    /** Pliegue: los botones se encogen hacia el de marcador y luego se ocultan. */
    private fun collapsePlaceButtons() {
                val column = binding.placesButtons
        val count = column.childCount
        if (count == 0) {
            binding.placesButtonsScroll.visibility = View.GONE
            return
        }
        val travel = 24 * context.resources.displayMetrics.density
        for (i in 0 until count) {
            val button = column.getChildAt(i)
            val animation = button.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f).translationY(travel)
                .setStartDelay(i * STAGGER_MS / 2)
                .setDuration(ANIMATION_MS * 2 / 3)
                .setInterpolator(AccelerateInterpolator())
            if (i == count - 1) {
                animation.withEndAction {
                    // Si entretanto se ha vuelto a desplegar, no se toca.
                    if (renderedPlacesShown == false) {
                        binding.placesButtonsScroll.visibility = View.GONE
                        binding.placesButtons.removeAllViews()
                    }
                }
            }
            animation.start()
        }
    }

    /** Si la lista o los botones de ubicaciones están abiertos (el botón de marcador se ve "pulsado"). */
    private var placesSheetOpen = false

    /**
     * Cerrado, el botón de marcador es neutro como los demás del mapa; abierto
     * (botones desplegados o lista a la vista), el gris del tono secundario.
     */
    private fun setPlacesButtonOpen(open: Boolean) {
        val button = binding.places
        // Cerrado, como los demás botones del mapa (neutro); abierto, el tono secundario.
        val foreground = if (open) MR.attr.colorOnSecondaryContainer else MR.attr.colorOnSurfaceVariant
        button.backgroundTintList = if (open) {
            ColorStateList.valueOf(MaterialColors.getColor(button, MR.attr.colorSecondaryContainer))
        } else {
            ContextCompat.getColorStateList(button.context, R.color.map_control)
        }
        button.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(button, foreground))
    }

    /**
     * Lista de ubicaciones guardadas: un toque y la cámara va allí. Pensada
     * para muchas: sólo crea las filas a la vista, las carpetas se abren y
     * cierran (con muchos sitios empiezan cerradas) y, con bastantes, hay
     * buscador (sin tildes, por nombre o carpeta).
     */
    fun showPicker(folder: String? = null) {
        val sheet = BottomSheetDialog(context)
        placesSheetOpen = true
        setPlacesButtonOpen(true)
        sheet.setOnDismissListener {
            placesSheetOpen = false
            setPlacesButtonOpen(false)
        }
        val content = SheetPlacesBinding.inflate(LayoutInflater.from(context))
        val current = places
        val folderOrder = viewModel.folderNames
        // Desde una carpeta de la columna de botones: la lista abre con esa carpeta abierta.
        var openFolders = folder?.let { setOf(it) } ?: PlaceList.initiallyOpen(current)
        var query = ""
        content.empty.isVisible = current.isEmpty()
        content.searchBox.isVisible = current.size >= PlaceList.SEARCH_FROM

        lateinit var adapter: PlacePickAdapter
        fun refresh() {
            val rows = PlaceList.rows(current, folderOrder, openFolders, query)
            adapter.submitList(rows)
            content.noResults.isVisible = current.isNotEmpty() && rows.isEmpty()
        }
        adapter = PlacePickAdapter(
            folderIcon = { PlaceIcon.folderDrawable(viewModel.folderIcon(it)) },
            onPlace = { place ->
                sheet.dismiss()
                onPlace(place)
            },
            onFolder = { name ->
                openFolders = if (name in openFolders) openFolders - name else openFolders + name
                refresh()
            },
        )
        content.list.layoutManager = LinearLayoutManager(context)
        content.list.adapter = adapter
        content.list.itemAnimator = null
        content.search.doAfterTextChanged {
            query = it?.toString().orEmpty()
            refresh()
            content.list.scrollToPosition(0)
        }
        refresh()
        folder?.let { name ->
            val index = adapter.currentList.indexOfFirst { it is PlaceListRow.Folder && it.name == name }
            if (index > 0) (content.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, 0)
        }

        content.saveView.setOnClickListener {
            sheet.dismiss()
            onSaveView()
        }
        sheet.setContentView(content.root)
        // La lista se desplaza dentro; la hoja, abierta del todo, sin pasar de 6/10 de pantalla.
        content.list.layoutParams = content.list.layoutParams.apply {
            if (current.size >= PlaceList.SEARCH_FROM) height = (context.resources.displayMetrics.heightPixels * 0.55).toInt()
        }
        content.list.capHeight(0.55)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
    }

    private companion object {
        const val ANIMATION_MS = 220L
        const val STAGGER_MS = 35L

        /** Botones como mucho en la columna (por nivel); con más, el último abre la lista. */
        const val MAX_BUTTONS = 8
    }
}
