package es.zazamoving.data.network

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.net.Service
import es.zazamoving.core.net.ServiceHealth
import es.zazamoving.core.net.ServiceStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Registro de todas las peticiones de la app, por servicio, para el panel de
 * diagnóstico de conexión. Vive en memoria mientras dure el proceso: no se
 * guarda nada ni sale del teléfono.
 */
object ConnectionLog {
    val health = ServiceHealth()

    private val _state = MutableStateFlow<Map<Service, ServiceStats>>(emptyMap())
    val state: StateFlow<Map<Service, ServiceStats>> = _state.asStateFlow()

    init {
        health.addListener { _state.value = it }
    }
}

/** Si la respuesta llegó pero no se pudo leer, lo apunta como fallo del servicio de [url]. */
fun <T> Outcome<T>.logIfUnreadable(url: String): Outcome<T> {
    val error = (this as? Outcome.Failure)?.error
    if (error is DataError.MalformedResponse) ConnectionLog.health.markUnreadable(url, error.detail.take(120))
    return this
}
