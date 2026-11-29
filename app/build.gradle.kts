import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.muppets.tuner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.muppets.tuner"
        minSdk = 26          // Android 8.0; covers nearly every phone in use
        targetSdk = 35
        // CI sets VERSION_CODE to its run number so each build installs over the last.
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 1
        versionName = "1.0"
    }

    // Release signing key: set muppetStoreFile, muppetStorePassword and
    // muppetKeyAlias in ~/.gradle/gradle.properties (never in this repo).
    // Without them, release builds are signed with your local debug key.
    val storeFilePath = providers.gradleProperty("muppetStoreFile").orNull
    signingConfigs {
        if (storeFilePath != null) create("release") {
            storeFile = file(storeFilePath)
            storePassword = providers.gradleProperty("muppetStorePassword").get()
            keyAlias = providers.gradleProperty("muppetKeyAlias").get()
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // No runtime libraries at all: just the Android framework + Kotlin stdlib.
    testImplementation("junit:junit:4.13.2")
}
