plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.hilt)
}

android {
    namespace = "es.zazamoving.core.network"
}

dependencies {
    api(project(":core:domain"))
    api(libs.okhttp)
    implementation(project(":core:common"))
    implementation(libs.kotlinx.coroutines.android)
}
