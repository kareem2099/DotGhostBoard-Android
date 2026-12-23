import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Keep upload credentials outside the checkout. CI can supply a protected file.
val signingFile = providers.environmentVariable("DGB_UPLOAD_PROPERTIES").orNull?.let(::file)
    ?: File(System.getProperty("user.home"), ".config/dotghostboard-play/upload.properties")
val uploadCredentials = signingFile.takeIf { it.exists() }?.let { f ->
    Properties().apply { f.inputStream().use(::load) }
}

android {
    namespace = "dev.dotsuite.ghostboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.dotsuite.ghostboard"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "1.0.0-beta03"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testProguardFiles("benchmark-rules.pro")
    }

    // Device tests run non-debuggable, so crypto timings reflect what users will see.
    testBuildType = "benchmark"
    sourceSets.getByName("androidTest").resources.directories.add("../core/crypto/src/test/resources")
    sourceSets.getByName("androidTest").resources.directories.add("../core/clipboard/src/test/resources")

    // `offline` never gets the INTERNET permission. `full` adds it from v1.2.0.
    flavorDimensions += "network"
    productFlavors {
        create("offline") { dimension = "network" }
        create("full") { dimension = "network" }
    }

    signingConfigs {
        uploadCredentials?.let { credentials ->
            create("upload") {
                storeFile = File(signingFile.parentFile, credentials.getProperty("storeFile"))
                storePassword = credentials.getProperty("storePassword")
                keyAlias = credentials.getProperty("keyAlias")
                keyPassword = credentials.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
        create("benchmark") {
            initWith(getByName("release"))
            // A separate app, so device tests never erase data in an installed copy.
            applicationIdSuffix = ".benchmark"
            // -Pdgb.minifyTests=true also checks that R8 doesn't break the native and crypto code.
            isMinifyEnabled = providers.gradleProperty("dgb.minifyTests").isPresent
            isShrinkResources = false
            proguardFile("benchmark-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.zxing.embedded)
    implementation(libs.zxing.core)
    implementation(project(":feature:lock"))
    implementation(project(":feature:vault"))
    implementation(project(":feature:keyboard"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.lifecycle.runtime)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.serialization.json)
}
