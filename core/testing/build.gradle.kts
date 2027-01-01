plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.android.library.compose)
}

android {
    namespace = "es.zazamoving.core.testing"
}

// Lo común de los tests: reglas de corrutinas y dobles de los repositorios.
dependencies {
    api(project(":core:domain"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
    api(libs.robolectric)
    api(libs.roborazzi)
    api(libs.roborazzi.compose)
    api(libs.androidx.compose.ui.test)
    api(libs.androidx.test.ext.junit)
    api(platform(libs.androidx.compose.bom))
}
