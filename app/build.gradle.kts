import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The Google Play upload key lives outside the repo. Its properties file (storeFile, storePassword,
// keyAlias, keyPassword) is found through the DIALER_THEMES_UPLOAD env var or the default path below.
val uploadProps = Properties().apply {
    val f = file(System.getenv("DIALER_THEMES_UPLOAD") ?: "${System.getProperty("user.home")}/.dialer-themes/upload.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.dialerthemes"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.dialerthemes"
        minSdk = 31
        targetSdk = 36
        versionCode = 9
        versionName = "1.7.1"
    }

    signingConfigs {
        if (uploadProps.getProperty("storeFile") != null) {
            create("upload") {
                storeFile = file(uploadProps.getProperty("storeFile"))
                storePassword = uploadProps.getProperty("storePassword")
                keyAlias = uploadProps.getProperty("keyAlias")
                keyPassword = uploadProps.getProperty("keyPassword")
            }
        }
    }

    // full: the GitHub build. Recents and call history read Android's call log.
    // play: the Google Play build. Play allows the call log only for the default phone app, so it
    // keeps its own list of calls for Recents and call history, and has no battery optimization request.
    flavorDimensions += "store"
    productFlavors {
        create("full") {
            dimension = "store"
            buildConfigField("boolean", "PLAY", "false")
            signingConfig = signingConfigs.getByName("debug")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "PLAY", "true")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            // R8 shrinks and optimizes the code; Compose is much faster in a release build.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signing comes from the flavor: full uses the local debug key so it installs over
            // earlier GitHub builds; play uses the upload key when it is present.
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
