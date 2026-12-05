package es.zazamoving.data.network

import es.zazamoving.core.DataError
import es.zazamoving.core.Outcome
import es.zazamoving.core.net.CallResult
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Cliente HTTP de toda la app, con tiempos de espera y el User-Agent puesto.
 * [cache] guarda lo que el servidor deja guardar (el RSS de Avanza trae ETag:
 * si no ha cambiado, contesta 304 sin cuerpo).
 */
fun zazaHttpClient(userAgent: String, cache: Cache? = null): OkHttpClient = OkHttpClient.Builder()
    .cache(cache)
    // Por defecto OkHttp hace 5 peticiones a la vez por servidor; una ruta en
    // bus pregunta por una decena de postes a la vez y se quedaban en cola.
    .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
    }
    .build()

/**
 * Hace un GET y devuelve el cuerpo en bytes, o el [DataError] que toque.
 * Ninguna excepción sale de aquí. Cada petición queda apuntada en
 * [ConnectionLog] (servicio, código, tiempo) para el panel de diagnóstico.
 * Un 200 sin cuerpo es un fallo ([DataError.EmptyResponse]): el portal lo
 * devuelve cuando se le cae el origen, y leerlo como lista vacía lo escondía.
 */
suspend fun OkHttpClient.getBytes(
    url: String,
    accept: String = "application/json",
    timeoutMillis: Long? = null,
): Outcome<ByteArray> {
    val request = Request.Builder().url(url).header("Accept", accept).get().build()
    val call = newCall(request)
    // Los tiempos en directo no pueden esperar los 30 s generales: mejor fallar pronto y reintentar.
    timeoutMillis?.let { call.timeout().timeout(it, TimeUnit.MILLISECONDS) }
    val started = System.nanoTime()
    fun log(result: CallResult) = ConnectionLog.health.record(url, result, (System.nanoTime() - started) / 1_000_000)
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // Cancelada por la app (se dejó de necesitar): no es un fallo del servidor.
                if (!call.isCanceled()) log(e.toCallResult())
                continuation.resume(Outcome.Failure(e.toDataError()))
            }

            override fun onResponse(call: Call, response: Response) {
                val outcome: Outcome<ByteArray> = try {
                    response.use {
                        if (it.isSuccessful) {
                            val bytes = it.body.bytes()
                            if (bytes.isEmpty()) {
                                log(CallResult.Empty)
                                Outcome.Failure(DataError.EmptyResponse)
                            } else {
                                log(CallResult.Ok(it.code, bytes.size.toLong()))
                                Outcome.Success(bytes)
                            }
                        } else {
                            log(CallResult.HttpError(it.code))
                            Outcome.Failure(DataError.ServerRefused(it.code))
                        }
                    }
                } catch (e: IOException) {
                    log(e.toCallResult())
                    Outcome.Failure(e.toDataError())
                }
                continuation.resume(outcome)
            }
        })
    }
}

/** Como [getBytes], pero devuelve el cuerpo como texto UTF-8. */
suspend fun OkHttpClient.getText(
    url: String,
    accept: String = "application/json",
    timeoutMillis: Long? = null,
): Outcome<String> = when (val bytes = getBytes(url, accept, timeoutMillis)) {
    is Outcome.Success -> Outcome.Success(bytes.value.toString(Charsets.UTF_8))
    is Outcome.Failure -> bytes
}

/** Petición HEAD sólo para abrir conexión; el resultado no importa. */
suspend fun OkHttpClient.head(url: String) {
    val call = newCall(Request.Builder().url(url).head().build())
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resume(Unit)
            override fun onResponse(call: Call, response: Response) {
                response.close()
                continuation.resume(Unit)
            }
        })
    }
}

private fun IOException.toCallResult(): CallResult = when (this) {
    is InterruptedIOException -> CallResult.Timeout
    else -> CallResult.NetworkError(javaClass.simpleName + (message?.let { ": " + it.take(80) } ?: ""))
}

private fun IOException.toDataError(): DataError = when (this) {
    is UnknownHostException -> DataError.Offline
    is InterruptedIOException -> DataError.Timeout // incluye SocketTimeoutException
    else -> DataError.Offline
}
