import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.evenvolume"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.evenvolume"
        // Android 8.0 is the oldest version that can install the app. On Android 8.x
        // the app opens and explains that Android 9 (API 28) or newer is required.
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
    }

    buildTypes {
        release {
            // Personal sideloading only: sign release with the local debug key so
            // Android Studio's "Build APK(s)" produces an installable file with no
            // extra setup. Create your own release key before publishing anywhere.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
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
}

// No third-party libraries: the app uses only Android framework APIs.
// That keeps the APK small and means there is no networking or analytics code.
dependencies {
}
