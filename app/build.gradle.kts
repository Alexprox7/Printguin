import java.time.Duration
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.alexprox7.printguin"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.alexprox7.printguin"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static"; targets += "brlaser" } }
    }

    // Firma: keystore.properties (locale, mai su git) o variabili d'ambiente (GitHub Actions). Senza chiave si usa quella di debug.
    val keyFile = rootProject.file("keystore.properties")
    val key = Properties().apply { if (keyFile.exists()) keyFile.inputStream().use(::load) }
    fun secret(name: String, env: String): String? = key.getProperty(name) ?: System.getenv(env)
    val store = secret("storeFile", "PRINTGUIN_KEYSTORE")
    if (store != null) signingConfigs.create("release") {
        storeFile = rootProject.file(store); storePassword = secret("storePassword", "PRINTGUIN_KEYSTORE_PASSWORD")
        keyAlias = secret("keyAlias", "PRINTGUIN_KEY_ALIAS"); keyPassword = secret("keyPassword", "PRINTGUIN_KEY_PASSWORD")
    }
    buildTypes { release {
        isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        ndk { debugSymbolLevel = "FULL" }
    } }

    externalNativeBuild { cmake { path = file("../native/CMakeLists.txt"); version = "3.22.1" } }
    // Il driver è un programma: il sistema deve estrarlo dall'APK, altrimenti non si può eseguire.
    packaging { jniLibs { useLegacyPackaging = true } }

    // Elenco delle lingue nelle impostazioni di Android 13+.
    androidResources { generateLocaleConfig = true }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = 3; it.timeout.set(Duration.ofMinutes(4)) } } }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
