package es.zazamoving.ui.alerts

import android.content.Context
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import es.zazamoving.R
import es.zazamoving.appContainer
import es.zazamoving.core.alerts.AlertSource
import es.zazamoving.core.alerts.Alerts
import es.zazamoving.core.alerts.ServiceAlert
import es.zazamoving.core.transport.BusStop
import es.zazamoving.core.transport.TramStop
import es.zazamoving.data.AlertsState
import es.zazamoving.databinding.FragmentAlertsBinding
import es.zazamoving.ui.MainViewModel
import es.zazamoving.ui.StopsUiState
import es.zazamoving.ui.common.Texts
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Avisos de servicio en dos tarjetas: incidencias del tranvía (en directo) y
 * alteraciones de bus de Avanza (las de tus líneas favoritas primero).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertsFragment : Fragment() {

    private var _binding: FragmentAlertsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel by activityViewModels()

    /** La rueda sólo sale si se ha pedido refrescar a mano (el RSS de Avanza tarda). */
    private var pulled = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAlertsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val repository = requireContext().appContainer.alertsRepository
        val adapter = AlertsAdapter(
            onOpen = { AlertSheetFragment.show(childFragmentManager, it) },
        )
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        binding.list.itemAnimator = null // sin parpadeos al llegar avisos nuevos
        binding.swipe.setOnRefreshListener {
            pulled = true
            repository.refreshInBackground(force = true)
        }

        // Un tic por minuto, para que la vigencia de los avisos siga al día con la pantalla abierta.
        val clock = flow {
            while (true) {
                emit(System.currentTimeMillis())
                delay(60_000)
            }
        }
        // De todo el estado del mapa sólo importan las líneas favoritas: la
        // posición llega cada pocos segundos y no debe repintar la lista.
        val mine = viewModel.state
            .map { stops -> favouriteLines(stops) }
            .distinctUntilChanged()
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Las pestañas ocultas siguen "empezadas": sin esto, la lista se recalculaba sin verse.
                shown.flatMapLatest { visible ->
                    if (!visible) {
                        emptyFlow()
                    } else {
                        combine(repository.state, mine, clock) { alerts, lines, now ->
                            alerts to rows(context, alerts, lines, now)
                        }
                    }
                }.flowOn(Dispatchers.Default).collect { (alerts, rows) ->
                    adapter.submitList(rows)
                    if (alerts.refreshing.isEmpty()) pulled = false
                    binding.swipe.isRefreshing = pulled && alerts.refreshing.isNotEmpty()
                }
            }
        }
    }

    private val shown = MutableStateFlow(!isHidden)

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        shown.value = !hidden
    }

    private fun favouriteLines(stops: StopsUiState): Set<String> {
        val favouriteStops = stops.allStops.filter { it.key in stops.favourites }
        return favouriteStops.filterIsInstance<BusStop>().flatMap { it.lines }.toSet() +
            (if (favouriteStops.any { it is TramStop }) setOf("L1") else emptySet())
    }

    private fun rows(
        context: Context,
        alerts: AlertsState,
        favouriteLines: Set<String>,
        now: Long,
    ): List<AlertRow> {
        val active = Alerts.active(alerts.snapshot, now)
        val rows = mutableListOf<AlertRow>(AlertRow.Title(context.getString(R.string.nav_alerts)))

        fun section(source: AlertSource, title: Int, empty: Int, items: List<AlertRow.Item>) {
            // "3 avisos · Actualizado a las 17:20": cuántos de un vistazo.
            val count = items.size.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.alerts_count, it, it) }
            val status = listOfNotNull(count, status(context, alerts, source).takeIf { it.isNotEmpty() }).joinToString(" · ")
            rows += AlertRow.Header(source, context.getString(title), status)
            when {
                items.isNotEmpty() -> rows += items
                alerts.snapshot.fetchedAt[source] != null ->
                    rows += AlertRow.Message(source, context.getString(empty))
                source in alerts.refreshing || !alerts.loaded ->
                    rows += AlertRow.Message(source, context.getString(R.string.alerts_loading))
                else -> rows += AlertRow.Message(source, context.getString(R.string.alerts_never_loaded))
            }
        }

        fun item(alert: ServiceAlert) = AlertRow.Item(AlertViews.card(context, alert, now, favouriteLines))

        val tram = active.filter { it.source == AlertSource.TRAM }.map { item(it) }
        section(AlertSource.TRAM, R.string.alerts_section_tram, R.string.alerts_tram_none, tram)

        val bus = active.filter { it.source == AlertSource.BUS }
            .sortedByDescending { Alerts.affects(it, favouriteLines) } // estable: dentro, por fecha
            .map { item(it) }
        section(AlertSource.BUS, R.string.alerts_section_bus, R.string.alerts_bus_none, bus)

        return rows
    }

    /**
     * "Actualizado a las 17:20", con el error corto si la última lectura falló.
     * De dónde salen los avisos se ve al abrir uno (y en "Diagnóstico de conexión").
     */
    private fun status(context: Context, alerts: AlertsState, source: AlertSource): String {
        val fetched = alerts.snapshot.fetchedAt[source]
        val error = alerts.errors[source]
        val time = fetched?.let { DateFormat.getTimeFormat(context).format(Date(it)) }
        return when {
            time != null && error != null -> context.getString(R.string.alerts_updated_error, time, Texts.shortError(context, error))
            time != null -> context.getString(R.string.alerts_updated, time)
            error != null -> Texts.shortError(context, error)
            else -> ""
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
