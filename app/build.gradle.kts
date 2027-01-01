import java.util.Properties

plugins {
    // AGP 9 ya incluye el soporte de Kotlin: no se aplica "org.jetbrains.kotlin.android".
    alias(libs.plugins.zazamoving.android.application)
    alias(libs.plugins.zazamoving.android.application.compose)
    alias(libs.plugins.zazamoving.hilt)
}

// Firma de las releases propias (GitHub): la clave nunca va en el repositorio.
// En local, keystore.properties (en .gitignore); en GitHub Actions, los
// secretos del repositorio como variables de entorno. Sin clave, el APK de
// release sale sin firmar: es lo que espera F-Droid, que firma con la suya.
val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

fun signingValue(key: String, env: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystore?.getProperty(key)

val storePath = signingValue("storeFile", "ZAZAMOVING_KEYSTORE")

android {
    namespace = "es.zazamoving"

    defaultConfig {
        applicationId = "es.zazamoving"
        // Súbelo en cada versión. (La 1.0.0 usó 1 y 11–14, uno por arquitectura.)
        versionCode = 20
        versionName = "1.0.6"

        // Novedades que la app enseña una vez tras actualizar: las mismas de la
        // release (fastlane/…/changelogs/<versionCode>.txt), sin copiarlas a mano.
        val whatsNew = rootProject.file("fastlane/metadata/android/es-ES/changelogs/$versionCode.txt")
            .takeIf { it.exists() }?.readText()?.trim().orEmpty()
        buildConfigField(
            "String", "WHATS_NEW",
            "\"" + whatsNew.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"",
        )
        // Las de versiones anteriores, para "Versiones anteriores" en la hoja de
        // novedades: de la más nueva a la más vieja, separadas por una línea en
        // blanco y con el nombre de la versión en la primera línea. Al subir de
        // versión, añade aquí la que se deja atrás (11–14 repetían la 1.0.0).
        val pastVersions = listOf(19 to "1.0.5", 18 to "1.0.4", 17 to "1.0.3", 16 to "1.0.2", 15 to "1.0.1", 1 to "1.0.0")
        val history = pastVersions.filter { (code, _) -> code < (versionCode ?: 0) }.mapNotNull { (code, name) ->
            rootProject.file("fastlane/metadata/android/es-ES/changelogs/$code.txt")
                .takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { "$name\n$it" }
        }.joinToString("\n\n")
        buildConfigField(
            "String", "WHATS_NEW_HISTORY",
            "\"" + history.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"",
        )

        // Un solo APK para móviles: las librerías nativas de MapLibre pesan
        // ~10 MB por arquitectura y x86 sólo lo usan emuladores.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        // Transitous pide un contacto en el User-Agent (transitous.org/api). Va en
        // gradle.properties (para que lo lleven también las compilaciones de
        // F-Droid) y local.properties puede cambiarlo para una compilación propia.
        val contact = rootProject.file("local.properties").takeIf { it.exists() }
            ?.readLines()?.firstOrNull { it.startsWith("zazamoving.contact=") }?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
            ?: (project.findProperty("zazamoving.contact") as String?)
            ?: ""
        buildConfigField("String", "CONTACT", "\"${contact.trim()}\"")

        // Repo de GitHub (owner/repo) para buscar versiones nuevas. Sólo lo pone
        // release.yml con GITHUB_REPOSITORY: vacío, la app no tiene actualizador.
        val updatesRepo = (project.findProperty("zazamoving.updates") as String?).orEmpty().trim()
            .takeIf { Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(it) }.orEmpty()
        buildConfigField("String", "UPDATES_REPO", "\"$updatesRepo\"")
    }

    testOptions.unitTests.isIncludeAndroidResources = true

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (storePath != null) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("storePassword", "ZAZAMOVING_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "ZAZAMOVING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "ZAZAMOVING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // La de pruebas se instala al lado de la publicada, sin chocar con ella
        // (otro identificador y otro nombre; nombre en src/debug/res).
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-pruebas"
            // Como la publicada (no depurable, con R8): en depuración Compose va mucho más
            // lento y las pruebas en el móvil no dirían cómo va de verdad.
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    packaging {
        jniLibs {
            // Comprimidas en el APK: la descarga pesa la mitad.
            useLegacyPackaging = true
        }
        resources {
            // Copias repetidas de licencias y metadatos de versión de AndroidX y
            // Kotlin que nada lee en tiempo de ejecución.
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.kotlin_module",
                "/META-INF/androidx/**",
                "DebugProbesKt.bin",
            )
        }
    }

    // F-Droid rechaza el bloque cifrado de "información de dependencias" que
    // AGP mete en el APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:domain"))
    implementation(project(":core:ui"))
    implementation(project(":feature:alerts"))
    implementation(project(":feature:favourites"))
    implementation(project(":feature:journey"))
    implementation(project(":feature:map"))
    implementation(project(":feature:nearby"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:stop"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.maplibre)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(project(":core:testing"))
}
