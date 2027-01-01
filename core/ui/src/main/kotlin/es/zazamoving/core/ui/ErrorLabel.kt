package es.zazamoving.core.ui

import androidx.annotation.StringRes
import es.zazamoving.core.DataError

/** El error en dos palabras ("Sin conexión"), para cabeceras y píldoras. */
@get:StringRes
val DataError.shortLabel: Int
    get() = when (this) {
        DataError.Offline -> R.string.error_short_offline
        DataError.Timeout -> R.string.error_short_timeout
        is DataError.NoLiveTimes -> R.string.error_short_no_times
        DataError.EmptyResponse -> R.string.error_short_empty
        else -> R.string.error_short_other
    }
