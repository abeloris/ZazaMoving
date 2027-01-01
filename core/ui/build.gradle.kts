plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.android.library.compose)
}

android {
    namespace = "es.zazamoving.core.ui"
}

// Piezas de pantalla que saben de ZazaMoving (insignias de modo, filas de llegadas…) y los textos.
dependencies {
    api(project(":core:designsystem"))
    api(project(":core:domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.collections.immutable)

    testImplementation(project(":core:testing"))
}
