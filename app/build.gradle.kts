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
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Sign release builds with the local debug key so they can be
            // sideloaded. Replace with a real key before publishing anywhere.
            signingConfig = signingConfigs.getByName("debug")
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
