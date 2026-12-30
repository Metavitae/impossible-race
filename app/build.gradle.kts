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
        versionCode = 153
        versionName = "0.97"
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
            buildConfigField("boolean", "PLAY", "false")
        }
        create("beta") {
            dimension = "edition"
            applicationIdSuffix = ".beta"
            resValue("string", "app_name", "Six Suns GP")
            buildConfigField("boolean", "LAB", "false")
            buildConfigField("String", "FILES", "\"SixSunsGP\"")
            buildConfigField("boolean", "TESTER", "false")
            buildConfigField("boolean", "PLAY", "false")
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
            buildConfigField("boolean", "PLAY", "false")
        }
        // play = the Google Play edition (founder, Dec 30): no Lab tools, invite gate, self-updater, diaries in Download, Nightlife
        // door or party button. Its own app id, permanent once it is on Play, so it can sit beside the beta on a test phone.
        create("play") {
            dimension = "edition"
            applicationId = "com.kithe.sixsunsgp"
            resValue("string", "app_name", "Six Suns GP")
            buildConfigField("boolean", "LAB", "false")
            buildConfigField("String", "FILES", "\"SixSunsGP\"")
            buildConfigField("boolean", "TESTER", "false")
            buildConfigField("boolean", "PLAY", "true")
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
    // The Play upload key: never in this repo. CI writes it from the repo's secrets; without it the .aab stays unsigned.
    val uploadKey = System.getenv("UPLOAD_KEY_FILE")
    if (uploadKey != null) signingConfigs.create("upload") {
        storeFile = file(uploadKey)
        storePassword = System.getenv("UPLOAD_KEY_PASSWORD")
        keyAlias = "sixsuns"
        keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
    }
    buildTypes {
        getByName("release") { isMinifyEnabled = false; signingConfig = signingConfigs.findByName("upload") }
        // not inspectable: Android double-checks every drawing call of an inspectable app, which made the POCO stutter (Dec 25).
        // -Pinspect makes the same version inspectable, only to copy and restore saves on the test phones (run-as).
        getByName("debug") { signingConfig = signingConfigs.getByName("debug"); isDebuggable = project.hasProperty("inspect") }
    }
    // The race rules are plain Java, shared with the computer tests.
    sourceSets["main"].java.srcDirs("src/main/java", "../engine/src/main/java")
    // the invite gate, testers' report, updater and Nightlife's door: in every edition except Google Play's
    for (e in listOf("lab", "beta", "circle")) sourceSets.getByName(e).java.srcDir("src/ours/java")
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
