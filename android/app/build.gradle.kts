import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Chiave di firma: la stessa degli altri APK di Horizon (keys/horizon-tablet.jks, esclusa da git).
// Cartella indicata da HORIZON_KEYS, altrimenti keys/ di Horizon-OS (questo repo è workspace/ di Horizon-OS).
val keysDir = (System.getenv("HORIZON_KEYS") ?: rootDir.resolve("../../keys").path).let(::File)
val hasKey = keysDir.resolve("horizon-tablet.jks").isFile

android {
    namespace = "org.horizon.workspace.app"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        // stesso id dell'app Wear OS: serve al Data Layer per collegare telefono e orologio
        applicationId = "org.horizon.workspace"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    signingConfigs {
        if (hasKey) create("horizon") {
            storeFile = keysDir.resolve("horizon-tablet.jks")
            storePassword = keysDir.resolve("horizon-tablet.pass").readText().trim()
            keyAlias = "horizon"
            keyPassword = storePassword
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasKey) signingConfig = signingConfigs.getByName("horizon")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
}
