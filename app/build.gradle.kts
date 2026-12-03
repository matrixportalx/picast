plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.matrixportalx.picast"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.matrixportalx.picast"
        minSdk = 24
        targetSdk = 35
        versionCode = 12
        versionName = "1.4.0"
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("PI_CAST_KEYSTORE")
            val ksFile = if (ks.isNullOrBlank()) null else rootProject.file(ks)
            if (ksFile != null && ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("PI_CAST_STORE_PASSWORD")
                keyAlias = System.getenv("PI_CAST_KEY_ALIAS")
                keyPassword = System.getenv("PI_CAST_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val ks = System.getenv("PI_CAST_KEYSTORE")
            if (!ks.isNullOrBlank() && rootProject.file(ks).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        // NewPipeExtractor java.nio kullanir; minSdk 33'ten dusuk oldugu icin gerekli
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.15" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // YouTube adreslerini telefonda cozmek icin (GPLv3)
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    // RSS akisi ve aciklama metni; NewPipe'in kullandigi surum (onda yalnizca runtime bagimlilik)
    implementation("org.jsoup:jsoup:1.24.1")
    // Video kucuk resimleri ve kanal avatarlari
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Bildirim / kilit ekrani kumandasi ve ses tuslari (MediaSession, uzaktan ses)
    implementation("androidx.media:media:1.7.0")
    testImplementation("junit:junit:4.13.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
