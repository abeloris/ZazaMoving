package es.zazamoving.ui.common

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import es.zazamoving.R

/** Utilidades de vistas que comparten varias pantallas. */

/** Página con las fuentes de datos de Transitous (rutas y atribuciones). */
const val TRANSITOUS_SOURCES_URL = "https://transitous.org/sources/"

val Context.isNightMode: Boolean
    get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

/** Abre [url] en el navegador; si no hay ninguno, no pasa nada. */
fun Fragment.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

/** Tras medirse, la vista no pasa de [fraction] de la altura de la pantalla (su contenido se desplaza). */
fun View.capHeight(fraction: Double) {
    post {
        val max = (resources.displayMetrics.heightPixels * fraction).toInt()
        if (height > max) layoutParams = layoutParams.apply { height = max }
    }
}

/** La tecla "Hecho" del teclado hace [action]. */
fun TextView.onImeDone(action: () -> Unit) {
    setOnEditorActionListener { _, actionId, _ ->
        (actionId == EditorInfo.IME_ACTION_DONE).also { if (it) action() }
    }
}

fun View.hideKeyboard() {
    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
}

/** Marca un interruptor sin disparar su listener (al pintar el estado guardado). */
fun CompoundButton.setCheckedQuietly(checked: Boolean, onChange: (Boolean) -> Unit) {
    setOnCheckedChangeListener(null)
    isChecked = checked
    setOnCheckedChangeListener { _, value -> onChange(value) }
}

/**
 * Fondo de fila agrupada (Material 3 Expressive): [outer] en los extremos del grupo,
 * [inner] entre filas. También pone la onda del toque con esa forma: clipToOutline
 * no sirve porque con esquinas distintas sólo recorta desde Android 13.
 */
fun View.groupedBackground(first: Boolean, last: Boolean, outer: Float, inner: Float, @AttrRes color: Int): MaterialShapeDrawable {
    val density = resources.displayMetrics.density
    val top = (if (first) outer else inner) * density
    val bottom = (if (last) outer else inner) * density
    val shape = ShapeAppearanceModel.builder()
        .setTopLeftCornerSize(top).setTopRightCornerSize(top)
        .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
        .build()
    val highlight = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorControlHighlight)
    foreground = RippleDrawable(ColorStateList.valueOf(highlight), null, MaterialShapeDrawable(shape))
    return MaterialShapeDrawable(shape).apply {
        fillColor = ColorStateList.valueOf(MaterialColors.getColor(this@groupedBackground, color))
    }
}

/**
 * Aparece subiendo un poco y fundiéndose; desaparece al revés. Se puede
 * llamar en cada pintado: sólo anima cuando cambia lo pedido, y la primera
 * vez (al crear la pantalla) se pone sin animación.
 */
fun View.showAnimated(show: Boolean) {
    val previous = getTag(R.id.tag_shown) as Boolean?
    if (previous == show) return
    setTag(R.id.tag_shown, show)
    animate().cancel()
    if (previous == null) {
        isVisible = show
        return
    }
    val travel = 16 * resources.displayMetrics.density
    if (show) {
        if (!isVisible) {
            alpha = 0f
            translationY = travel
            isVisible = true
        }
        animate().alpha(1f).translationY(0f).setDuration(SHOW_MS).start()
    } else {
        animate().alpha(0f).translationY(travel).setDuration(SHOW_MS * 2 / 3)
            .withEndAction {
                isVisible = false
                alpha = 1f
                translationY = 0f
            }
            .start()
    }
}

private const val SHOW_MS = 220L
