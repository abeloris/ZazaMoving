plugins {
    alias(libs.plugins.zazamoving.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

// Lógica pura, sin Android: parseo de las fuentes, modelo, rutas, búsqueda y distancias.
dependencies {
    implementation(libs.kotlinx.serialization.json)
}
