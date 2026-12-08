package es.zazamoving.ui.settings

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.Outcome
import es.zazamoving.core.journey.PlanOptions
import es.zazamoving.core.journey.WalkingPace
import es.zazamoving.core.navigation.BiziPass
import es.zazamoving.data.ThemeColor
import es.zazamoving.data.ThemeMode
import es.zazamoving.databinding.FragmentSettingsBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.common.TRANSITOUS_SOURCES_URL
import es.zazamoving.ui.common.UpdateSheet
import es.zazamoving.ui.common.openUrl
import es.zazamoving.ui.common.setCheckedQuietly
import es.zazamoving.ui.connection.ConnectionSheetFragment
import java.util.Locale
import kotlinx.coroutines.launch

/** Ajustes: rutas, navegación y mapa (lo que más se toca) arriba; apariencia, diagnóstico y fuentes de datos después. */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        buildColorSwatches()
        // Cada ritmo con su velocidad, para saber qué significa "lento" o "rápido".
        listOf(
            binding.paceSlow to (WalkingPace.SLOW to R.string.pace_slow),
            binding.paceNormal to (WalkingPace.NORMAL to R.string.pace_normal),
            binding.paceBrisk to (WalkingPace.BRISK to R.string.pace_brisk),
        ).forEach { (button, pair) ->
            val (pace, label) = pair
            button.text = getString(R.string.pace_button, getString(label), kmh(pace))
            // Dos líneas (nombre y velocidad), sin cortar con "…".
            button.maxLines = 2
            button.ellipsize = null
        }
        binding.sources.setOnClickListener { openUrl(TRANSITOUS_SOURCES_URL) }
        binding.version.text = getString(R.string.settings_version, es.zazamoving.BuildConfig.VERSION_NAME)
        binding.version.setOnClickListener {
            (activity as? androidx.appcompat.app.AppCompatActivity)?.let { es.zazamoving.ui.common.WhatsNew.show(it) }
        }
        binding.openDiagnostics.setOnClickListener { ConnectionSheetFragment.show(parentFragmentManager) }
        setUpUpdates()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.themeMode.collect(::renderTheme) }
                launch { viewModel.themeColor.collect(::renderColor) }
                launch { viewModel.planOptions.collect(::renderPlanOptions) }
                launch { viewModel.smartBiziStations.collect { _binding?.smartBizi?.toggle?.setCheckedQuietly(it, viewModel::setSmartBiziStations) } }
                launch { viewModel.biziPass.collect(::renderBiziPass) }
                launch { viewModel.navKeepScreenOn.collect { _binding?.keepScreenOn?.toggle?.setCheckedQuietly(it, viewModel::setNavKeepScreenOn) } }
                launch { viewModel.showPois.collect { _binding?.showPois?.toggle?.setCheckedQuietly(it, viewModel::setShowPois) } }
                launch { viewModel.navHideTabs.collect { _binding?.hideTabs?.toggle?.setCheckedQuietly(it, viewModel::setNavHideTabs) } }
                launch { viewModel.navTilt3d.collect { _binding?.navTilt3d?.toggle?.setCheckedQuietly(it, viewModel::setNavTilt3d) } }
                launch {
                    viewModel.connectionDiagnostics.collect { on ->
                        val binding = _binding ?: return@collect
                        binding.connectionDiagnostics.toggle.setCheckedQuietly(on, viewModel::setConnectionDiagnostics)
                        binding.openDiagnostics.isVisible = on
                    }
                }
                launch {
                    viewModel.placesAsButtons.collect { asButtons ->
                        _binding?.placesAsButtons?.toggle?.setCheckedQuietly(asButtons, viewModel::setPlacesAsButtons)
                    }
                }
            }
        }
    }

    /** Buscar actualizaciones: sólo en las versiones de GitHub. */
    private fun setUpUpdates() {
        val updater = requireContext().appContainer.updater
        val preferences = requireContext().appContainer.preferences
        binding.updatesGroup.isVisible = updater.enabled
        if (!updater.enabled) return
        binding.checkUpdates.setOnClickListener { button ->
            val activity = activity as? AppCompatActivity ?: return@setOnClickListener
            button.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val outcome = updater.check()
                _binding?.checkUpdates?.isEnabled = true
                val found = (outcome as? Outcome.Success)?.value
                when {
                    found != null -> UpdateSheet.show(activity, found, updater)
                    outcome is Outcome.Success -> Toast.makeText(activity, R.string.update_up_to_date, Toast.LENGTH_SHORT).show()
                    else -> Toast.makeText(activity, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    preferences.autoUpdates.collect { on ->
                        _binding?.autoUpdates?.toggle?.setCheckedQuietly(on) { value ->
                            viewLifecycleOwner.lifecycleScope.launch { preferences.setAutoUpdates(value) }
                        }
                    }
                }
                launch {
                    updater.available.collect { release ->
                        _binding?.checkUpdates?.text = release?.let { getString(R.string.settings_updates_available, it.version) }
                            ?: getString(R.string.settings_updates_check)
                    }
                }
            }
        }
    }

    /**
     * Cuadrícula de muestras redondas, todas a la vista, con su nombre debajo.
     * La elegida lleva un aro y una marca. Tocar una guarda el color y recrea
     * la pantalla con él.
     */
    private fun buildColorSwatches() {
        val context = requireContext()
        val density = resources.displayMetrics.density
        val size = (52 * density).toInt()
        val colors = ThemeColor.entries.filter { it != ThemeColor.WALLPAPER || DynamicColors.isDynamicColorAvailable() }
        colors.chunked(COLORS_PER_ROW).forEach { rowColors ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowColors.forEach { color ->
                val cell = LinearLayout(context).apply {
                    tag = color
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, (6 * density).toInt(), 0, (10 * density).toInt())
                    isClickable = true
                    isFocusable = true
                    contentDescription = getString(color.label)
                    setOnClickListener {
                        if (viewModel.themeColor.value != color) viewModel.setThemeColor(color) { activity?.recreate() }
                    }
                }
                val swatch = ImageView(context).apply {
                    val pad = (14 * density).toInt()
                    setPadding(pad, pad, pad, pad)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val label = TextView(context).apply {
                    text = getString(color.label)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
                    setPadding(0, (4 * density).toInt(), 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                cell.addView(swatch, LinearLayout.LayoutParams(size, size))
                cell.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                row.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(COLORS_PER_ROW - rowColors.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f)) }
            binding.colors.addView(row)
        }
    }

    private fun swatchFill(color: ThemeColor): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        if (color == ThemeColor.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Los tres acentos del fondo de pantalla, en rueda: "los colores del sistema".
            gradientType = GradientDrawable.SWEEP_GRADIENT
            colors = intArrayOf(
                requireContext().getColor(android.R.color.system_accent1_400),
                requireContext().getColor(android.R.color.system_accent2_400),
                requireContext().getColor(android.R.color.system_accent3_400),
                requireContext().getColor(android.R.color.system_accent1_400),
            )
        } else {
            setColor(color.seed.toInt())
        }
    }

    private fun renderColor(selected: ThemeColor) {
        val binding = _binding ?: return
        val density = resources.displayMetrics.density
        val ring = MaterialColors.getColor(binding.colors, com.google.android.material.R.attr.colorOnSurface)
        for (r in 0 until binding.colors.childCount) {
            val row = binding.colors.getChildAt(r) as ViewGroup
            for (c in 0 until row.childCount) {
                val cell = row.getChildAt(c) as? LinearLayout ?: continue
                val color = cell.tag as? ThemeColor ?: continue
                val swatch = cell.getChildAt(0) as ImageView
                val on = color == selected
                // La elegida: aro del color del texto alrededor, separado por un hueco, y marca blanca.
                swatch.background = if (on) {
                    LayerDrawable(
                        arrayOf(
                            GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setStroke((2.5f * density).toInt(), ring)
                            },
                            swatchFill(color),
                        ),
                    ).apply { setLayerInset(1, (5 * density).toInt(), (5 * density).toInt(), (5 * density).toInt(), (5 * density).toInt()) }
                } else {
                    swatchFill(color)
                }
                swatch.setImageResource(if (on) R.drawable.ic_check else 0)
                swatch.imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                cell.isSelected = on
            }
        }
    }

    private val themeListener = MaterialButtonToggleGroup.OnButtonCheckedListener { _, checkedId, isChecked ->
        if (!isChecked) return@OnButtonCheckedListener
        val selected = when (checkedId) {
            R.id.theme_light -> ThemeMode.LIGHT
            R.id.theme_dark -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
        if (selected != viewModel.themeMode.value) viewModel.setThemeMode(selected)
    }

    private val paceListener = MaterialButtonToggleGroup.OnButtonCheckedListener { _, checkedId, isChecked ->
        if (!isChecked) return@OnButtonCheckedListener
        viewModel.setWalkingPace(
            when (checkedId) {
                R.id.pace_slow -> WalkingPace.SLOW
                R.id.pace_brisk -> WalkingPace.BRISK
                else -> WalkingPace.NORMAL
            },
        )
    }

    /** Se escribe al tocar, sin botón de aplicar; vale para la siguiente ruta que se calcule. */
    private val biziPassListener = MaterialButtonToggleGroup.OnButtonCheckedListener { _, checkedId, isChecked ->
        if (!isChecked) return@OnButtonCheckedListener
        viewModel.setBiziPass(
            when (checkedId) {
                R.id.bizi_pass_day -> BiziPass.DAY
                R.id.bizi_pass_single -> BiziPass.SINGLE
                else -> BiziPass.YEAR_OR_MONTH
            },
        )
    }

    private fun renderBiziPass(pass: BiziPass) {
        val binding = _binding ?: return
        binding.biziPassGroup.removeOnButtonCheckedListener(biziPassListener)
        binding.biziPassGroup.check(
            when (pass) {
                BiziPass.YEAR_OR_MONTH -> R.id.bizi_pass_year
                BiziPass.DAY -> R.id.bizi_pass_day
                BiziPass.SINGLE -> R.id.bizi_pass_single
            },
        )
        binding.biziPassGroup.addOnButtonCheckedListener(biziPassListener)
        binding.biziPassDetail.setText(
            when (pass) {
                BiziPass.YEAR_OR_MONTH -> R.string.bizi_pass_detail_year
                BiziPass.DAY -> R.string.bizi_pass_detail_day
                BiziPass.SINGLE -> R.string.bizi_pass_detail_single
            },
        )
    }

    private fun renderPlanOptions(options: PlanOptions) {
        val binding = _binding ?: return
        binding.paceGroup.removeOnButtonCheckedListener(paceListener)
        binding.paceGroup.check(
            when (options.pace) {
                WalkingPace.SLOW -> R.id.pace_slow
                WalkingPace.NORMAL -> R.id.pace_normal
                WalkingPace.BRISK -> R.id.pace_brisk
            },
        )
        binding.paceGroup.addOnButtonCheckedListener(paceListener)
        binding.paceDetail.text = getString(R.string.pace_detail, options.pace.minutesPerKm, kmh(options.pace))
        binding.accessibleRoutes.toggle.setCheckedQuietly(options.accessible, viewModel::setAccessibleRoutes)
        binding.preferBikeLanes.toggle.setCheckedQuietly(options.preferBikeLanes, viewModel::setPreferBikeLanes)
    }

    private fun renderTheme(mode: ThemeMode) {
        val group = _binding?.themeGroup ?: return
        // Quitar el listener mientras se marca, para no reaplicar el tema en bucle.
        group.removeOnButtonCheckedListener(themeListener)
        group.check(
            when (mode) {
                ThemeMode.SYSTEM -> R.id.theme_system
                ThemeMode.LIGHT -> R.id.theme_light
                ThemeMode.DARK -> R.id.theme_dark
            },
        )
        group.addOnButtonCheckedListener(themeListener)
    }

    private fun kmh(pace: WalkingPace): String = String.format(Locale.forLanguageTag("es"), "%.1f", pace.kmPerHour)

    private companion object {
        const val COLORS_PER_ROW = 4
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
