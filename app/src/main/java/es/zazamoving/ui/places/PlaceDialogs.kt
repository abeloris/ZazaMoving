package es.zazamoving.ui.places

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import es.zazamoving.R
import es.zazamoving.core.geo.Coordinates
import es.zazamoving.core.places.PlaceFolder
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.databinding.DialogIconPickerBinding
import es.zazamoving.databinding.SheetPlaceSaveBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.capHeight
import es.zazamoving.ui.common.dp
import es.zazamoving.ui.common.groupedBackground
import es.zazamoving.ui.common.hideKeyboard
import es.zazamoving.ui.common.onImeDone
import com.google.android.material.R as MR

/** Diálogos de ubicaciones y carpetas, compartidos por el mapa y Favoritos. */
object PlaceDialogs {

    /**
     * Guarda una ubicación nueva en [position]: pide nombre (propuesto, [name];
     * si se deja vacío, "Ubicación N"), icono y carpeta, y avisa con el nombre
     * elegido en [onSaved].
     */
    fun saveNew(
        context: Context,
        viewModel: MainViewModel,
        position: Coordinates,
        name: String,
        address: String,
        zoom: Double = SavedPlace.DEFAULT_ZOOM,
        onSaved: (String) -> Unit,
    ) {
        val fallback = name.ifBlank { context.getString(R.string.place_default_name, viewModel.savedPlaces.value.size + 1) }
        askPlace(context, R.string.place_new_title, name, SavedPlace.DEFAULT_ICON, fallback, address, "", viewModel.folders.value) { chosen, icon, folder ->
            viewModel.addPlace(chosen, position, zoom, icon, folder, address)
            onSaved(chosen)
        }
    }

    /**
     * Hoja inferior para guardar o editar una ubicación, como "Guardar" en
     * Google Maps: [title] con la calle ([address]) debajo; icono y nombre
     * (vacío = [fallback]); y "Guardar en" con "Sin carpeta", [folders] y
     * "Nueva carpeta".
     */
    fun askPlace(
        context: Context,
        @StringRes title: Int,
        initialName: String,
        initialIcon: String,
        fallback: String,
        address: String,
        initialFolder: String,
        folders: List<PlaceFolder>,
        onSave: (name: String, icon: String, folder: String) -> Unit,
    ) {
        val binding = SheetPlaceSaveBinding.inflate(LayoutInflater.from(context))
        val sheet = BottomSheetDialog(context)
        binding.title.setText(title)
        binding.address.text = address
        binding.address.isVisible = address.isNotBlank()
        // El campo admite SavedPlace.MAX_NAME_LENGTH caracteres: se recorta antes
        // para que setSelection no apunte más allá del texto.
        binding.name.setText(SavedPlace.cleanName(initialName))
        binding.name.setSelection(binding.name.length())

        var icon = PlaceIcon.of(initialIcon)
        binding.iconButton.setImageResource(icon.drawable)
        TooltipCompat.setTooltipText(binding.iconButton, binding.iconButton.contentDescription)
        binding.iconButton.setOnClickListener {
            binding.name.hideKeyboard()
            pickIcon(context, context.getString(R.string.place_icon_title), icon) {
                icon = it
                binding.iconButton.setImageResource(it.drawable)
            }
        }

        var options = folders
        var folder = initialFolder.takeIf { name -> folders.any { it.name == name } }.orEmpty()
        fun renderFolders() {
            binding.folders.removeAllViews()
            val rows = listOf(FolderOption("", R.drawable.ic_bookmark, context.getString(R.string.place_no_folder))) +
                options.map { FolderOption(it.name, PlaceIcon.folderDrawable(it.icon), it.name) } +
                FolderOption(null, R.drawable.ic_create_new_folder, context.getString(R.string.folder_new))
            rows.forEachIndexed { index, option ->
                val row = folderRow(context, option, checked = option.name == folder)
                row.background = row.groupedBackground(index == 0, index == rows.lastIndex, outer = 16f, inner = 4f, MR.attr.colorSurfaceContainerHighest)
                row.foreground = RippleDrawable(
                    ColorStateList.valueOf(MaterialColors.getColor(row, android.R.attr.colorControlHighlight)), null, row.background,
                )
                row.setOnClickListener {
                    val name = option.name
                    if (name != null) {
                        folder = name
                        renderFolders()
                    } else {
                        askText(context, R.string.folder_new, "", R.string.folder_name_hint) { typed ->
                            val clean = SavedPlace.cleanName(typed)
                            if (options.none { it.name == clean }) options = options + PlaceFolder(clean)
                            folder = clean
                            renderFolders()
                        }
                    }
                }
                binding.folders.addView(
                    row,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = if (index == 0) 0 else context.dp(2f) },
                )
            }
        }
        renderFolders()
        // Con muchas carpetas la lista se desplaza y el botón sigue a la vista.
        binding.foldersScroll.capHeight(0.35)

        val save = {
            onSave(binding.name.text?.toString()?.trim().orEmpty().ifEmpty { fallback }, icon.key, folder)
            sheet.dismiss()
        }
        binding.save.setOnClickListener { save() }
        binding.name.onImeDone(save)
        sheet.setContentView(binding.root)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        // El teclado, abierto ya, empuja la hoja hacia arriba. ADJUST_RESIZE está
        // marcado obsoleto (por las ventanas de borde a borde), pero es lo que
        // usan las hojas de Material para subir con el teclado.
        @Suppress("DEPRECATION")
        sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheet.show()
        binding.name.requestFocus()
    }

    /** Una opción de "Guardar en". [name] vacío = sin carpeta; null = "Nueva carpeta". */
    private data class FolderOption(val name: String?, @DrawableRes val icon: Int, val label: String)

    private fun folderRow(context: Context, option: FolderOption, checked: Boolean): View {
        val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0)
        val muted = MaterialColors.getColor(context, MR.attr.colorOnSurfaceVariant, 0)
        val text = MaterialColors.getColor(context, MR.attr.colorOnSurface, 0)
        val highlighted = checked || option.name == null
        val iconSize = context.dp(24f)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(52f)
            setPadding(context.dp(16f), 0, context.dp(12f), 0)
            isClickable = true
            isFocusable = true
            isSelected = checked
            contentDescription = option.label
            addView(
                ImageView(context).apply {
                    setImageResource(option.icon)
                    imageTintList = ColorStateList.valueOf(if (highlighted) accent else muted)
                },
                LinearLayout.LayoutParams(iconSize, iconSize),
            )
            addView(
                TextView(context).apply {
                    this.text = option.label
                    setTextAppearance(MR.style.TextAppearance_Material3_BodyLarge)
                    setTextColor(if (option.name == null) accent else text)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(16f) },
            )
            if (checked) {
                addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.ic_check)
                        imageTintList = ColorStateList.valueOf(accent)
                    },
                    LinearLayout.LayoutParams(iconSize, iconSize),
                )
            }
        }
    }

    /** Pide un texto corto (nombre de carpeta). Vacío no hace nada. */
    fun askText(context: Context, @StringRes title: Int, initial: String, @StringRes hint: Int, onOk: (String) -> Unit) {
        val field = TextInputEditText(context).apply {
            setText(initial)
            setSelection(initial.length)
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(SavedPlace.MAX_NAME_LENGTH))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val frame = FrameLayout(context).apply {
            val pad = context.dp(24f)
            setPadding(pad, pad / 3, pad, 0)
            addView(TextInputLayout(context).apply { setHint(hint); addView(field) })
        }
        val ok = { field.text?.toString()?.trim().orEmpty().takeIf { it.isNotEmpty() }?.let(onOk) }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(frame)
            .setPositiveButton(R.string.save) { _, _ -> ok() }
            .setNegativeButton(R.string.cancel, null)
            .create()
        field.onImeDone {
            ok()
            dialog.dismiss()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    /** Sólo el selector de icono, con "Por defecto" para volver al de carpeta. */
    fun askIcon(context: Context, title: String, initialIcon: String, onPick: (icon: String) -> Unit) {
        pickIcon(context, title, PlaceIcon.entries.firstOrNull { it.key == initialIcon }, onDefault = { onPick(PlaceFolder.DEFAULT_ICON) }) {
            onPick(it.key)
        }
    }

    /**
     * Selector de icono en su propio diálogo, por apartados y con el elegido
     * marcado y a la vista. Tocar un icono lo elige y cierra.
     */
    private fun pickIcon(context: Context, title: String, initial: PlaceIcon?, onDefault: (() -> Unit)? = null, onPick: (PlaceIcon) -> Unit) {
        val binding = DialogIconPickerBinding.inflate(LayoutInflater.from(context))
        var dialog: AlertDialog? = null
        fillIconGrid(context, binding.icons, initial) { icon ->
            onPick(icon)
            dialog?.dismiss()
        }
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(binding.root)
            .setNegativeButton(R.string.cancel, null)
        onDefault?.let { builder.setNeutralButton(R.string.folder_icon_default) { _, _ -> it() } }
        dialog = builder.show()
        binding.scroll.capHeight(0.65)
        initial?.let { chosen ->
            binding.scroll.post {
                val row = binding.icons.findViewWithTag<View>(chosen)?.parent?.parent as? View ?: return@post
                binding.scroll.scrollTo(0, (row.top - binding.scroll.height / 3).coerceAtLeast(0))
            }
        }
    }

    /** Iconos redondos en filas de [ICONS_PER_ROW], con el título de cada apartado encima; el elegido, relleno. */
    private fun fillIconGrid(context: Context, grid: ViewGroup, initial: PlaceIcon?, onPick: (PlaceIcon) -> Unit) {
        val size = context.dp(44f)
        val pad = context.dp(10f)
        val gap = context.dp(4f)
        val accent = MaterialColors.getColor(grid, androidx.appcompat.R.attr.colorPrimary)
        val onAccent = MaterialColors.getColor(grid, MR.attr.colorOnPrimary)
        val idle = MaterialColors.getColor(grid, MR.attr.colorOnSurfaceVariant)
        val titles = PlaceIcon.sections.associate { (title, first) -> first to title }
        // Cada apartado empieza en el icono que lo abre.
        val sections = PlaceIcon.entries.fold(mutableListOf<MutableList<PlaceIcon>>()) { acc, icon ->
            if (icon in titles || acc.isEmpty()) acc += mutableListOf<PlaceIcon>()
            acc.last() += icon
            acc
        }
        sections.forEach { icons ->
            titles[icons.first()]?.let { title ->
                grid.addView(
                    TextView(context).apply {
                        setText(title)
                        setTextAppearance(MR.style.TextAppearance_Material3_LabelMedium)
                        setTextColor(idle)
                        setPadding(gap * 2, gap * 3, 0, gap)
                    },
                )
            }
            icons.chunked(ICONS_PER_ROW).forEach { rowIcons ->
                val row = LinearLayout(context)
                rowIcons.forEach { icon ->
                    val on = icon == initial
                    val view = ImageView(context).apply {
                        tag = icon
                        setPadding(pad, pad, pad, pad)
                        setImageResource(icon.drawable)
                        imageTintList = ColorStateList.valueOf(if (on) onAccent else idle)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (on) setColor(accent) else setStroke(context.dp(1f), idle)
                        }
                        contentDescription = context.getString(icon.label)
                        TooltipCompat.setTooltipText(this, contentDescription)
                        setOnClickListener { onPick(icon) }
                    }
                    // Cada icono en una celda de igual ancho; el círculo, de tamaño fijo y centrado.
                    val cell = FrameLayout(context).apply { addView(view, FrameLayout.LayoutParams(size, size, Gravity.CENTER)) }
                    row.addView(cell, LinearLayout.LayoutParams(0, size + 2 * gap, 1f))
                }
                repeat(ICONS_PER_ROW - rowIcons.size) { row.addView(View(context), LinearLayout.LayoutParams(0, size, 1f)) }
                grid.addView(row)
            }
        }
    }

    private const val ICONS_PER_ROW = 6
}
