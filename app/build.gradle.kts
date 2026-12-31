plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.simplebook"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.simplebook"
        minSdk = 24
        targetSdk = 34
        versionCode = 42
        versionName = "3.1.1"
        testInstrumentationRunner = "com.simplebook.RecognitionDeviceCheck"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
    sourceSets["androidTest"].java.srcDir("../tests")
}

dependencies {
    // Compose BOM：统一各 Compose 库版本
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")

    // 本地离线 OCR（中文）：无障碍截图识别支付成功界面
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
}
