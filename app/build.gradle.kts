plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.wyseterm"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.wyseterm"
        // 26 because JSch uses java.util.Base64.
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core"))
    // Maintained fork of JSch with modern algorithms (and optional legacy ones).
    implementation("com.github.mwiede:jsch:0.2.20")
}
