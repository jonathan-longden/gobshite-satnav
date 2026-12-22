plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.gobshite.satnav"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.jonathanlongden.mouthymaps"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.11.0"
        // Real phones only (keeps the APK smaller): 64-bit and 32-bit ARM.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // TEST-ONLY signing key, so every CI build can install over the previous one.
    // A separate, private upload key will be created for the Google Play release (Stage 9).
    signingConfigs {
        getByName("debug") {
            storeFile = file("test-signing.keystore")
            storePassword = "gobshite-test"
            keyAlias = "gobshite-test"
            keyPassword = "gobshite-test"
        }
    }

    buildTypes {
        release {
            // Optimised (non-debug) build: Compose apps are far smoother outside debug mode.
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug") // test key until Play release

            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    packaging {
        resources { excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES") }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Map rendering (BSD-2). Tiles come from OpenFreeMap (OpenStreetMap data).
    implementation("org.maplibre.gl:android-sdk:11.8.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // On-device neural speech (Apache 2.0). The AAR is downloaded by CI from the
    // k2-fsa/sherpa-onnx GitHub release (see .github/workflows/build-apk.yml).
    implementation(files("libs/sherpa-onnx-1.13.6.aar"))
    // Unpacking downloaded voice files (.tar.bz2).
    implementation("org.apache.commons:commons-compress:1.27.1")
}
