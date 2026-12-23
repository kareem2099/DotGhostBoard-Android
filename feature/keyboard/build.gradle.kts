plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.dotsuite.ghostboard.feature.keyboard"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:data"))
    implementation(libs.androidx.core)
    constraints {
        // androidx.core alone asks for older versions of these, which aren't in the dependency
        // verification list. These are the versions the app already resolves and verifies.
        implementation(libs.androidx.collection)
        implementation(libs.androidx.annotation)
        implementation(libs.androidx.lifecycle.runtime.base)
        implementation(libs.androidx.lifecycle.common)
    }

    testImplementation(libs.junit)
}
