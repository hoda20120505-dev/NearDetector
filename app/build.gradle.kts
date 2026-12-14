plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.neardetector"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.neardetector"
        minSdk = 26
        targetSdk = 34
        // タグ(v1.2 など)とActionsの実行番号から自動で決まる
        versionCode = (project.findProperty("appVersionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("appVersionName") as String?) ?: "1.0"
    }

    signingConfigs {
        create("fixed") {
            storeFile = file("release-key.keystore")
            storePassword = "neardetector"
            keyAlias = "neardetector"
            keyPassword = "neardetector"
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("fixed")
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("com.google.mlkit:face-detection:16.1.6")
}
