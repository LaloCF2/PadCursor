plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lalocf.padcursor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lalocf.padcursor"
        minSdk = 34          // Android 14: primera versión que entrega los joysticks a un servicio en segundo plano
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    val store = System.getenv("PADCURSOR_KEYSTORE")
    signingConfigs {
        if (!store.isNullOrEmpty()) create("propia") {
            storeFile = file(store)
            storePassword = System.getenv("PADCURSOR_PASSWORD")
            keyAlias = "padcursor"
            keyPassword = System.getenv("PADCURSOR_PASSWORD")
            storeType = "PKCS12"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("propia") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
