// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
// The Baseline Profile generator and the Macrobenchmarks (docs/performance.md). Every task here that
// runs a test needs a device; a plain build (assembleDebug, the gate) compiles nothing from this module.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.haithamassoli.naqi.baselineprofile"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    targetProjectPath = ":app"

    defaultConfig {
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

baselineProfile {
    // The device in ANDROID_SERIAL (or every attached one); no Gradle-managed emulator.
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.uiautomator)
}
