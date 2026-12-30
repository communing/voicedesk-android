plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.voicedesk.phone"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // Eigene Fassung weitergeben? Dann bitte eine eigene Kennung, einen eigenen Namen und ein eigenes Symbol (README.md)
        applicationId = "app.voicedesk.probe"
        minSdk = 29
        targetSdk = 36
        versionCode = 13        // je veröffentlichter Fassung um eins höher, dazu ein Tag „v<Nummer>“
        versionName = "0.4"
    }
    buildFeatures { compose = true }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "1200m"; it.systemProperty("robolectric.dependency.dir", ""); it.systemProperties.remove("robolectric.dependency.dir"); it.systemProperty("maven.repo.local", "/cache/m2"); it.systemProperty("roborazzi.test.record", "true"); it.outputs.upToDateWhen { false } } } }
    buildTypes {
        release { isMinifyEnabled = false }
        // x86_64 braucht nur der Emulator
        debug { ndk { abiFilters += "x86_64" } }
        release { ndk { abiFilters += "arm64-v8a" } }
    }
    // Bibliotheken gepackt ausliefern: kleinere Datei zum Herunterladen
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.0")
    // QR-Code zum Verbinden (Apache 2.0)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.core:core-ktx:1.19.1")
    // Gespräche übers Internet mit Betrieben (NetCall.kt)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Telefonteil: SIP über TLS, SRTP, Echounterdrückung (AGPLv3), Fassung ohne Video
    implementation("org.linphone.no-video:linphone-sdk-android:5.5.52")
    // Wecken über Google ohne eigenes Firebase-Projekt (Apache 2.0)
    implementation("org.unifiedpush.android:connector:3.3.6")
    implementation("org.unifiedpush.android:embedded-fcm-distributor:3.1.0")
    // Bilder-Test: zeichnet jede Seite mit Beispieldaten auf dem Rechner
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.84.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.84.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
