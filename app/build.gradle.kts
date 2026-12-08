plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.codyncspot"
    // Compile against the SDK in the build image; behaviour is pinned by targetSdk.
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.codyncspot"
        minSdk = 29
        // The Echo Spot runs LineageOS 18.1 = Android 11 = API 30. Ask before changing.
        targetSdk = 30
        versionCode = 1
        versionName = "0.1.0"
        // The Spot is 32-bit only.
        ndk { abiFilters += "armeabi-v7a" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        // targetSdk 30 is on purpose (sideloaded to one device, never Play).
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
        abortOnError = true
    }
}

dependencies {
    testImplementation(libs.junit)
}
