plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.bmodroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bmodroid"
        // attachAccessibilityOverlayToDisplay - the only route to the cover panel -
        // was added in API 34, so there is nothing this app can do on older releases.
        minSdk = 34
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // The Razr is arm64; ship only that ABI of the sherpa-onnx natives (drops ~3/4 of ~49 MB).
        ndk { abiFilters += "arm64-v8a" }
    }

    // Keep the Piper model uncompressed so sherpa-onnx can mmap it straight from the APK.
    androidResources {
        noCompress += "onnx"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.window)

    // BMO's Piper text-to-speech voice. Vendored AAR (no Maven coordinate):
    // sherpa-onnx 1.13.4 — https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.4
    implementation(files("libs/sherpa-onnx-1.13.4.aar"))

    // On-device adb (pairing + connect) for the boot self-start prototype.
    implementation(libs.libadb.android)
    implementation(libs.conscrypt.android)
    implementation(libs.sun.security.android)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    // org.json is provided by the Android platform at runtime but stubbed in unit tests;
    // pull the real implementation in for SseParserTest. Test scope only.
    testImplementation(libs.json)
}
