plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Номер сборки передаёт GitHub Actions: gradle assembleDebug -PverCode=<номер>
val verCode: Int = (project.findProperty("verCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.example.schedule"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.schedule"
        minSdk = 26
        targetSdk = 35
        versionCode = verCode
        versionName = "1.$verCode"
    }
    // Постоянный ключ подписи: благодаря ему новые версии ставятся поверх старой без удаления.
    signingConfigs {
        create("fixed") {
            storeFile = file("schedule.jks")
            storePassword = "schedule2026"
            keyAlias = "schedule"
            keyPassword = "schedule2026"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
