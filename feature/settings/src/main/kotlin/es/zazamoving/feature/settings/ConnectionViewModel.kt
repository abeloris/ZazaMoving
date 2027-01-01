package es.zazamoving.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import es.zazamoving.core.net.HealthStatus
import es.zazamoving.core.net.ServiceStats
import es.zazamoving.data.ConnectionChecker
import es.zazamoving.data.network.ConnectionLog
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConnectionUiState(
    /** Primero lo que falla; dentro de cada grupo, en el orden del catálogo. */
    val services: List<ServiceStats> = emptyList(),
    val nowMillis: Long = 0,
    val probing: Boolean = false,
)

/** Diagnóstico de conexión: un resumen por servicio de las peticiones desde que se abrió la app. */
@HiltViewModel
class ConnectionViewModel @Inject constructor(private val checker: ConnectionChecker) : ViewModel() {

    private val probing = MutableStateFlow(false)

    // Cada 5 s se repinta aunque no haya peticiones nuevas, para que "hace X s" avance.
    private val ticks = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(5_000)
        }
    }

    val state: StateFlow<ConnectionUiState> = combine(ConnectionLog.state, ticks, probing.asStateFlow()) { stats, now, busy ->
        ConnectionUiState(
            services = stats.values.sortedWith(compareBy<ServiceStats> { order(it.status) }.thenBy { it.service.ordinal }),
            nowMillis = now,
            probing = busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionUiState())

    /** Pregunta a la vez a todos los servicios. */
    fun probe() {
        if (probing.value) return
        probing.value = true
        viewModelScope.launch {
            try {
                checker.probe()
            } finally {
                probing.value = false
            }
        }
    }

    fun reset() = ConnectionLog.health.reset()

    private fun order(status: HealthStatus) = when (status) {
        HealthStatus.FAILING -> 0
        HealthStatus.DEGRADED -> 1
        HealthStatus.OK -> 2
        HealthStatus.UNUSED -> 3
    }
}
