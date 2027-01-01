plugins {
    alias(libs.plugins.zazamoving.android.library)
    alias(libs.plugins.zazamoving.android.room)
    alias(libs.plugins.zazamoving.hilt)
}

android {
    namespace = "es.zazamoving.core.database"
}

dependencies {
    api(project(":core:domain"))
}
