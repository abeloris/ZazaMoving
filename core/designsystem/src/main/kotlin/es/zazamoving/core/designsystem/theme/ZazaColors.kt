package es.zazamoving.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Colores propios que no son del tema Material: los de cada modo (Bizi Zaragoza
 * #54A097, Avanza #DB291C, tranvía #00CC00), ajustados para que encima se lea
 * siempre el blanco (3:1 o más), la disponibilidad de las Bizi y el estado de
 * las conexiones. En oscuro, algo más luminosos.
 */
@Immutable
data class ZazaColors(
    val bizi: Color,
    val bus: Color,
    val tram: Color,
    val walk: Color,
    /** Bizi: el color de la marca si hay bastantes bicis, más apagado si quedan pocas, gris si ninguna. */
    val availabilityGood: Color,
    val availabilityLow: Color,
    val availabilityNone: Color,
    val availabilityOff: Color,
    val healthOk: Color,
    val healthDegraded: Color,
    val healthFailing: Color,
    val healthUnused: Color,
    /**
     * Fondo de los controles sobre el mapa: blanco puro de día, para que destaquen sobre
     * el mapa (más gris); de noche, el gris más claro de la superficie. Lo pone el tema.
     */
    val mapControl: Color = Color.White,
)

internal val LightZazaColors = ZazaColors(
    bizi = Color(0xFF46867E),
    bus = Color(0xFFDB291C),
    tram = Color(0xFF009900),
    walk = Color(0xFF757575),
    availabilityGood = Color(0xFF46867E),
    availabilityLow = Color(0xFF5C7A77),
    availabilityNone = Color(0xFF6E7776),
    availabilityOff = Color(0xFF858585),
    healthOk = Color(0xFF2E7D32),
    healthDegraded = Color(0xFFB26A00),
    healthFailing = Color(0xFFC62828),
    healthUnused = Color(0xFF858585),
)

internal val DarkZazaColors = LightZazaColors.copy(
    bizi = Color(0xFF54A097),
    tram = Color(0xFF00A800),
    availabilityGood = Color(0xFF54A097),
    availabilityLow = Color(0xFF60807C),
    availabilityNone = Color(0xFF717A79),
    availabilityOff = Color(0xFF8C8C8C),
)

val LocalZazaColors = staticCompositionLocalOf { LightZazaColors }
