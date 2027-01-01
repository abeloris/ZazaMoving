package es.zazamoving.core.testing

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage

/**
 * Captura de una pantalla en la JVM (Robolectric + Roborazzi): no hay emulador, así se ve
 * cómo queda. Las imágenes van a build/screenshots/<nombre>.png.
 */
fun ComposeContentTestRule.screenshot(name: String, content: @Composable () -> Unit) {
    setContent(content)
    onRoot().captureRoboImage("build/screenshots/$name.png")
}
