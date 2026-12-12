plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mahi902.weblet"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mahi902.weblet"
        minSdk = 26
        targetSdk = 34
        versionCode = 16
        versionName = "1.10.0"
    }

    // One fixed key for every build so each new APK installs over the previous one (CI would otherwise
    // generate a random debug key per run). This is a public, non-secret key; see docs/DISTRIBUTION.md.
    signingConfigs {
        create("shared") {
            storeFile = file(System.getenv("SIGNING_KEYSTORE") ?: "weblet-debug.keystore")
            storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "weblet"
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    // Sandboxed JavaScript engine for widget scripts (pure Java, interpreted mode, no Java access exposed).
    implementation("org.mozilla:rhino:1.7.15")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
