plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.dotsuite.ghostboard.feature.lock"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    api(project(":core:data"))
    api(project(":core:ui"))
    api(libs.androidx.biometric)
    // Biometric alone brings in a Fragment too old for the activity result request codes
    // that Activity 1.13 generates, which crashes the system file picker.
    api(libs.androidx.fragment)

    implementation(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.activity.compose)
}
