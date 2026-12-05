package es.zazamoving.ui.alerts

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.databinding.SheetAlertBinding
import es.zazamoving.ui.common.openUrl
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Un aviso entero: texto completo, líneas y enlace a la fuente. */
class AlertSheetFragment : BottomSheetDialogFragment() {

    private var _binding: SheetAlertBinding? = null
    private val binding get() = _binding!!

    private val alertId: String by lazy { requireArguments().getString(ARG_ID).orEmpty() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetAlertBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val alerts = requireContext().appContainer.alertsRepository
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                alerts.state.map { state -> state.snapshot.alerts.firstOrNull { it.id == alertId } to state.loaded }
                    .collect { (alert, loaded) ->
                        when {
                            alert != null -> render(alert)
                            loaded -> dismissAllowingStateLoss() // ya no está vigente
                        }
                    }
            }
        }
    }

    private fun render(alert: ServiceAlert) {
        val binding = _binding ?: return
        val context = requireContext()
        AlertViews.paintIcon(binding.icon, alert.source)
        binding.meta.text = AlertViews.meta(context, alert, System.currentTimeMillis())
        binding.title.text = alert.title
        AlertViews.fillLines(binding.lines, alert)
        val body = listOfNotNull(
            alert.body.takeIf { it.isNotBlank() },
            alert.stops.takeIf { it.isNotEmpty() }?.let { getString(R.string.alerts_at_stops, it.joinToString(", ")) },
        ).joinToString("\n\n")
        binding.body.text = body
        binding.body.isVisible = body.isNotEmpty()
        binding.source.text = getString(
            when (alert.source) {
                AlertSource.TRAM -> R.string.alerts_source_tram
                AlertSource.BUS -> R.string.alerts_source_bus
            },
        )
        val url = alert.url
        binding.moreInfo.isVisible = url != null
        binding.moreInfo.setOnClickListener { url?.let { openUrl(it) } }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_ID = "alert_id"
        private const val TAG = "alert_sheet"

        fun show(manager: FragmentManager, alertId: String) {
            (manager.findFragmentByTag(TAG) as? AlertSheetFragment)?.dismissAllowingStateLoss()
            AlertSheetFragment().apply { arguments = Bundle().apply { putString(ARG_ID, alertId) } }.show(manager, TAG)
        }
    }
}
