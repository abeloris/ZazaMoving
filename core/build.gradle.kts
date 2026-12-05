plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Módulo de lógica pura: nada de Android. Se testea en la JVM.
// Bytecode Java 11 para que el mismo código corra en API 26.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        // Las anotaciones de los parámetros-propiedad (@StringRes val …) van también al campo, como será por defecto.
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
