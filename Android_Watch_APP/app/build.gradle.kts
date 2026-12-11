plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.batterywatch"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.batterywatch"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "2026/12/11-1"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.wear.tiles:tiles:1.4.0")
    implementation("androidx.concurrent:concurrent-futures:1.1.0")
}
