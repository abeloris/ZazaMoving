plugins {
    alias(libs.plugins.zazamoving.jvm.library)
    alias(libs.plugins.zazamoving.hilt)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
}
