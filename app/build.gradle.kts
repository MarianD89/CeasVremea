import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ro.ceasvremea.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ro.ceasvremea.app"
        minSdk = 19          // Android 4.4 KitKat
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        multiDexEnabled = false
    }

    signingConfigs {
        create("ceas") {
            storeFile = file("ceas.keystore")
            storePassword = "radioro123"
            keyAlias = "radioro"
            keyPassword = "radioro123"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("ceas")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("ceas")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Modern TLS (TLS 1.2/1.3) for old Android versions such as 4.4
    implementation("org.conscrypt:conscrypt-android:2.5.2")
}
