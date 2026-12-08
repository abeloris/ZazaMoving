package es.zazamoving.ui.connection

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.net.CallResult
import es.zazamoving.core.net.FeatureSummary
import es.zazamoving.core.net.HealthStatus
import es.zazamoving.core.net.Service
import es.zazamoving.core.net.ServiceStats
import es.zazamoving.data.network.ConnectionLog
import es.zazamoving.databinding.ItemServiceHealthBinding
import es.zazamoving.databinding.SheetConnectionBinding
import es.zazamoving.ui.common.Texts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Panel de diagnóstico de conexión (opción de ajustes para usuarios técnicos):
 * un resumen por servicio de las peticiones hechas desde que se abrió la app.
 */
class ConnectionSheetFragment : BottomSheetDialogFragment() {

    private var _binding: SheetConnectionBinding? = null
    private var probing = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetConnectionBinding.inflate(inflater, container, false)
        return _binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = _binding ?: return
        binding.probe.setOnClickListener { probe() }
        binding.reset.setOnClickListener { ConnectionLog.health.reset() }
        // Cada 5 s se repinta aunque no haya peticiones nuevas, para que "hace X s" avance.
        val ticks = flow { while (true) { emit(Unit); delay(5_000) } }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(ConnectionLog.state, ticks) { stats, _ -> stats }.collect(::render)
            }
        }
    }

    private fun probe() {
        if (probing) return
        probing = true
        _binding?.probe?.apply {
            isEnabled = false
            setText(R.string.connection_probing)
        }
        val container = requireContext().appContainer
        viewLifecycleOwner.lifecycleScope.launch {
            container.probeConnections()
            probing = false
            _binding?.probe?.apply {
                isEnabled = true
                setText(R.string.connection_probe)
            }
        }
    }

    private fun render(stats: Map<Service, ServiceStats>) {
        val binding = _binding ?: return
        val context = requireContext()
        binding.list.removeAllViews()
        binding.empty.isVisible = stats.isEmpty()
        binding.summary.text = summary(context, FeatureSummary.of(stats))
        binding.summary.isVisible = stats.isNotEmpty()
        // Primero lo que falla; dentro de cada grupo, en el orden del catálogo.
        val ordered = stats.values.sortedWith(compareBy<ServiceStats> { order(it.status) }.thenBy { it.service.ordinal })
        val now = System.currentTimeMillis()
        ordered.forEach { item ->
            val row = ItemServiceHealthBinding.inflate(layoutInflater, binding.list, true)
            val color = ContextCompat.getColor(context, colorOf(item.status))
            row.dot.backgroundTintList = ColorStateList.valueOf(color)
            row.name.text = getString(nameOf(item.service))
            row.host.text = item.service.host.ifEmpty { item.last?.endpoint.orEmpty() }
            row.status.text = getString(statusText(item.status))
            row.status.setTextColor(color)
            row.detail.text = detail(context, item, now)
        }
    }

    private fun detail(context: Context, item: ServiceStats, now: Long): String {
        val lines = mutableListOf<String>()
        item.last?.let { last ->
            lines += getString(R.string.connection_last, resultText(context, last.result), last.durationMillis.toInt(), ago(now, last.atMillis))
            lines += last.endpoint
        }
        lines += getString(
            R.string.connection_counts,
            resources.getQuantityString(R.plurals.connection_calls, item.calls, item.calls),
            resources.getQuantityString(R.plurals.connection_failures, item.failures, item.failures),
            (item.averageMillis ?: 0).toInt(),
        )
        item.lastFailure?.takeIf { it != item.last }?.let { failure ->
            lines += getString(R.string.connection_last_failure, ago(now, failure.atMillis), resultText(context, failure.result))
        }
        if (item.consecutiveFailures > 0) {
            lines += getString(R.string.connection_last_success, item.lastSuccessMillis?.let { ago(now, it) } ?: getString(R.string.connection_never))
        }
        return lines.joinToString("\n")
    }

    private fun summary(context: Context, summary: FeatureSummary): String {
        if (summary.looksLikeOwnConnection) return getString(R.string.health_summary_offline)
        val parts = mutableListOf<String>()
        if (summary.down.isEmpty()) {
            parts += getString(R.string.health_summary_ok)
        } else {
            parts += getString(R.string.health_summary_down, Texts.joinNames(context, summary.down.map { Texts.featureName(context, it) }))
        }
        if (summary.working.isNotEmpty() && summary.down.isNotEmpty()) {
            parts += getString(R.string.health_summary_working, Texts.joinNames(context, summary.working.map { Texts.featureName(context, it) }))
        }
        return parts.joinToString("\n\n")
    }

    private fun ago(now: Long, then: Long): String {
        val seconds = ((now - then) / 1000).coerceAtLeast(0)
        return when {
            seconds < 60 -> getString(R.string.connection_ago_s, seconds)
            seconds < 3600 -> getString(R.string.connection_ago_min, seconds / 60)
            else -> getString(R.string.connection_ago_h, seconds / 3600)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "connection"

        fun show(manager: FragmentManager) {
            if (manager.findFragmentByTag(TAG) == null) ConnectionSheetFragment().show(manager, TAG)
        }

        private fun order(status: HealthStatus) = when (status) {
            HealthStatus.FAILING -> 0
            HealthStatus.DEGRADED -> 1
            HealthStatus.OK -> 2
            HealthStatus.UNUSED -> 3
        }

        @ColorRes
        fun colorOf(status: HealthStatus): Int = when (status) {
            HealthStatus.OK -> R.color.health_ok
            HealthStatus.DEGRADED -> R.color.health_degraded
            HealthStatus.FAILING -> R.color.health_failing
            HealthStatus.UNUSED -> R.color.health_unused
        }

        private fun statusText(status: HealthStatus) = when (status) {
            HealthStatus.OK -> R.string.connection_status_ok
            HealthStatus.DEGRADED -> R.string.connection_status_degraded
            HealthStatus.FAILING -> R.string.connection_status_failing
            HealthStatus.UNUSED -> R.string.connection_status_unused
        }

        fun nameOf(service: Service) = when (service) {
            Service.BIZI_GBFS -> R.string.service_bizi_gbfs
            Service.PORTAL_BIZI -> R.string.service_portal_bizi
            Service.PORTAL_BUS_STOPS -> R.string.service_portal_bus_stops
            Service.PORTAL_BUS_TIMES -> R.string.service_portal_bus_times
            Service.PORTAL_BUS_LINES -> R.string.service_portal_bus_lines
            Service.PORTAL_TRAM -> R.string.service_portal_tram
            Service.AVANZA_TIMES -> R.string.service_avanza_times
            Service.AVANZA_ALERTS -> R.string.service_avanza_alerts
            Service.TRANSITOUS -> R.string.service_transitous
            Service.PHOTON -> R.string.service_photon
            Service.NOMINATIM -> R.string.service_nominatim
            Service.GITHUB -> R.string.service_github
            Service.OTHER -> R.string.service_other
        }

        fun resultText(context: Context, result: CallResult): String = when (result) {
            is CallResult.Ok -> context.getString(R.string.result_ok, result.statusCode, sizeText(result.bytes))
            is CallResult.HttpError -> context.getString(R.string.result_http, result.statusCode)
            CallResult.Empty -> context.getString(R.string.result_empty)
            is CallResult.NoData -> context.getString(R.string.result_no_data, result.statusCode)
            CallResult.Timeout -> context.getString(R.string.result_timeout)
            is CallResult.NetworkError -> context.getString(R.string.result_network, result.detail)
            is CallResult.Unreadable -> context.getString(R.string.result_unreadable, result.detail)
        }

        private fun sizeText(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${bytes / 1024} KB"
    }
}
