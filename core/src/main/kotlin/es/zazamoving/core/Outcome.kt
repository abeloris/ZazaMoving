package es.zazamoving.core

import kotlinx.serialization.json.Json

/**
 * Resultado de una operación que puede fallar. Los fallos se devuelven como un
 * valor más, sin excepciones; la capa Android traduce cada [DataError] a un
 * mensaje (ver Texts).
 */
sealed interface Outcome<out T> {
    data class Success<out T>(val value: T) : Outcome<T>
    data class Failure(val error: DataError) : Outcome<Nothing>
}

sealed interface DataError {
    data object Offline : DataError

    data object Timeout : DataError

    /** El servidor respondió con un código HTTP de error. */
    data class ServerRefused(val statusCode: Int) : DataError

    /**
     * El portal del Ayuntamiento respondió, pero no pudo hablar con su propio
     * origen (Avanza): `{"status":400,"mensaje":"...connect timed out"}`.
     */
    data class UpstreamUnavailable(val detail: String) : DataError

    /** La respuesta no tiene la forma esperada. [detail] es para depurar, no se enseña. */
    data class MalformedResponse(val detail: String) : DataError

    data class LocalStorageFailure(val detail: String) : DataError

    /**
     * El servidor contestó 200 pero sin cuerpo. Es lo que hace el portal del
     * Ayuntamiento cuando se le cae el origen de Bizi o del tranvía.
     */
    data object EmptyResponse : DataError

    /**
     * La parada existe pero su fuente no publica tiempos: Avanza contesta 500
     * en los postes sin servicio a esa hora o suprimidos (p. ej. por obras), y
     * los buses de barrio rural no tienen tiempos en directo.
     */
    data class NoLiveTimes(val reason: NoLiveTimesReason) : DataError

    /**
     * Si es un fallo rápido y pasajero que merece repetir la petición al
     * momento (conexión cortada, 502/503). Un [Timeout] no: repetirlo dobla la espera.
     */
    val isTransient: Boolean
        get() = this == Offline || this == EmptyResponse || (this is ServerRefused && statusCode >= 502)
}

enum class NoLiveTimesReason {
    /** Avanza no da tiempos para el poste ahora mismo. */
    NOT_PUBLISHED,

    /** Bus de barrio rural: no hay tiempos en directo. */
    RURAL_BUS,
}

/** El mismo lector de JSON para todas las APIs: ignora los campos que no conoce y tolera nulos. */
internal val lenientJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}
