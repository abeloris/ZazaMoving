plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.hilt)
}

android {
    namespace = "es.zazamoving.core.datastore"
}

dependencies {
    api(project(":core:domain"))
    api(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
}
