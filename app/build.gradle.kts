plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.impossiblerace"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.metavitae.impossiblerace"
        minSdk = 29
        targetSdk = 34
        versionCode = 30
        versionName = "0.14.4"
    }
    buildFeatures { buildConfig = true }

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
        getByName("debug") { signingConfig = signingConfigs.getByName("debug") }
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
    implementation("com.google.ar:core:1.44.0")
}
