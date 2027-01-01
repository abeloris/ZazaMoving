plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.android.library.compose)
}

android {
    namespace = "es.zazamoving.core.designsystem"
}

dependencies {
    api(project(":core:domain"))
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
}
