plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.impossiblerace"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.metavitae.impossiblerace"
        minSdk = 29
        targetSdk = 36
        versionCode = 140
        versionName = "0.86"
    }
    buildFeatures { buildConfig = true; resValues = true }

    // Two editions side by side on the same phone (founder 2026-11-11):
    //  lab  = ours, with the tests and building tools (the same app id as every build before)
    //  beta = the clean one for players, before the beauty pass; every race is still recorded on the phone
    flavorDimensions += "edition"
    productFlavors {
        create("lab") {
            dimension = "edition"
            resValue("string", "app_name", "Six Suns GP Lab")
            buildConfigField("boolean", "LAB", "true")
            buildConfigField("String", "FILES", "\"ImpossibleRace\"")
            buildConfigField("boolean", "TESTER", "false")
        }
        create("beta") {
            dimension = "edition"
            applicationIdSuffix = ".beta"
            resValue("string", "app_name", "Six Suns GP")
            buildConfigField("boolean", "LAB", "false")
            buildConfigField("String", "FILES", "\"SixSunsGP\"")
            buildConfigField("boolean", "TESTER", "false")
        }
        // circle = the testers' edition (founder 2026-11-12, "full Handloft copy"): the beta plus the Kithe VIP Circle invite
        // code, a daily report of races played, and UPDATE. Never on the founder's own phones.
        create("circle") {
            dimension = "edition"
            applicationIdSuffix = ".test"
            resValue("string", "app_name", "Six Suns GP Test")
            buildConfigField("boolean", "LAB", "false")
            buildConfigField("String", "FILES", "\"SixSunsGPTest\"")
            buildConfigField("boolean", "TESTER", "true")
        }
    }

    // Test-only key (not a release key) kept in the repo so every CI build installs over the last one on the test phones.
    signingConfigs {
        getByName("debug") {
            storeFile = file("race-debug.jks")
            storePassword = "android"
            keyAlias = "race"
            keyPassword = "android"
        }
    }
    buildTypes {
        // not inspectable: Android double-checks every drawing call of an inspectable app, which made the POCO stutter (Dec 25).
        // -Pinspect makes the same version inspectable, only to copy and restore saves on the test phones (run-as).
        getByName("debug") { signingConfig = signingConfigs.getByName("debug"); isDebuggable = project.hasProperty("inspect") }
    }
    // The race rules are plain Java, shared with the computer tests.
    sourceSets["main"].java.srcDirs("src/main/java", "../engine/src/main/java")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.google.ar:core:1.58.0")
    // QR codes for the watch-by-link address
    implementation("com.google.zxing:core:3.5.3")
    // FileProvider, so the testers' UPDATE can hand the downloaded app to Android's installer
    implementation("androidx.core:core:1.12.0")
}
