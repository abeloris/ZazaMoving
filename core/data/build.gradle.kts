plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.hilt)
}

android {
    namespace = "es.zazamoving.core.data"
}

dependencies {
    api(project(":core:domain"))
    api(project(":core:common"))
    api(project(":core:datastore"))
    api(project(":core:network"))
    implementation(project(":core:database"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
