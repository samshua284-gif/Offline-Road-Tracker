plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.samshua.offlineroadtracker"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.samshua.offlineroadtracker"
        minSdk = 23
        targetSdk = 35
        versionCode = 134
        versionName = "1.133.0"
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // Native vector map engine with support for persistent offline regions.
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Optional Google Drive app-data backup only; no account is needed
    // for the offline map or for file backup. 21.6.0 keeps minSdk 23
    // (Android 6) for weak phones; 22.0.0 requires minSdk 24.
    implementation("com.google.android.gms:play-services-auth:21.6.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
