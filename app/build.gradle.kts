plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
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
        // CI (.github/workflows/spot-release.yml) passes a bigger number on every run; local builds stay 1.
        versionCode = (project.findProperty("spotVersionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("spotVersionName") as String?) ?: "0.1.0-dev"
        // The Spot is 32-bit only.
        ndk { abiFilters += "armeabi-v7a" }
    }

    // Shared debug key in the repo: every worktree/container signs the same way,
    // so installs on the Spot never hit INSTALL_FAILED_UPDATE_INCOMPATIBLE. Debug only, not secret.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // Debug builds (./dev/install-spot) are a separate app, "Codync Spot (dev)", next to the
        // release app that brain installs from main, so they never clash over the signing key.
        getByName("debug") {
            applicationIdSuffix = ".dev"
        }
        // release: unsigned here; CI signs it in the GitHub environment "spot-release".
    }

    sourceSets {
        getByName("main") {
            // Upstream Codync's LICENSE and NOTICE (third_party/codync/) ship in the APK as assets/codync/.
            assets.srcDir(rootProject.file("third_party"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests {
            // Robolectric needs the merged resources (round screenshots, RoundScreenshotTest).
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roundshots.dir", rootProject.file("screenshots/round").absolutePath)
                it.maxHeapSize = "1g"
                // Robolectric downloads its Android jars (android-all) into maven.repo.local, by default
                // ~/.m2, which a fresh container doesn't keep. Keep them in the shared Gradle cache.
                System.getenv("GRADLE_USER_HOME")?.let { home ->
                    it.systemProperty("maven.repo.local", "$home/robolectric-m2")
                }
            }
        }
    }

    lint {
        // targetSdk 30 is on purpose (sideloaded to one device, never Play).
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
        abortOnError = true
    }
}

dependencies {
    // Approved by the owner (#11, #12); versions as upstream Codync v2.58.3 apps/android. Add new ones only via #12.
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
}
