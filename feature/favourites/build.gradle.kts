plugins {
    alias(libs.plugins.zazamoving.android.feature)
}

android {
    namespace = "es.zazamoving.feature.favourites"
}

dependencies {
    implementation(libs.reorderable)
}
