plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.usbdemo"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.usbdemo"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("usbautolaunch") {
            storeFile = rootProject.file("usbautolaunch.jks")
            storePassword = "Password123"
            keyAlias = "key0"
            keyPassword = "Password123"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("usbautolaunch")
        }
        release {
            signingConfig = signingConfigs.getByName("usbautolaunch")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
