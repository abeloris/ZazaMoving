package es.zazamoving.core.ui.places

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Icono de una fila de ubicación (redondo, color del tema) o de carpeta (cuadrado, tono secundario). */
@Composable
fun PlaceAvatar(@DrawableRes icon: Int, folder: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .background(
                if (folder) colors.secondaryContainer else colors.primary,
                if (folder) RoundedCornerShape(11.dp) else CircleShape,
            ),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (folder) colors.onSecondaryContainer else colors.onPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}
