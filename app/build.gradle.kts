plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.matrixportalx.picast"
    // GeckoView 161 compileSdk 37.2 ister
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "dev.matrixportalx.picast"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "2.0.0-test2"
        // GeckoView yalnizca arm64 paketiyle (tumlesik paket 244 MB)
        ndk { abiFilters += "arm64-v8a" }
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
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // GeckoView'in native kitapliklari (~150 MB) APK'da sikistirilmis dursun: indirme 214 MB -> ~90 MB.
        // Kurulumda acilip uygulama klasorune yazilir.
        jniLibs.useLegacyPackaging = true
    }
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
    // Web sekmesi: Firefox motoru (Google WebView yerine). play-services-fido (WebAuthn) disarida:
    // Picast'te giris anahtari kullanilmiyor, Google Play Hizmetleri'ne bag istenmiyor.
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:161.0.20261130185826") {
        exclude(group = "com.google.android.gms")
    }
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
