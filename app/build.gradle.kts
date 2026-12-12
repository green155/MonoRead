plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.inkreader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.inkreader"
        minSdk = 30          // Boox Palma: Android 11
        targetSdk = 35
        versionCode = 20
        versionName = "0.11.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // One fixed key for every build: updates install over each other wherever the APK was
    // built, and Google sign-in (Drive sync) recognises the app by this key's SHA-1.
    signingConfigs {
        getByName("debug") {
            storeFile = file("monoread-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" }
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("com.google.android.gms:play-services-auth:21.5.1") // Google sign-in for Drive sync

    // Book engines
    implementation("com.artifex.mupdf:fitz:1.28.5")          // PDF, XPS, EPUB, FB2, MOBI, CBZ, TXT, HTML, MD, DOCX/XLSX/PPTX, images (AGPL)
    implementation("com.anthropic:anthropic-java:3.21.0")    // Claude: explain a passage in the book's context
    implementation("com.github.junrar:junrar:7.6.1")         // CBR (RAR4)
    implementation("org.apache.commons:commons-compress:1.28.0") // CB7
    implementation("org.tukaani:xz:1.12")                    // LZMA for 7z

    testImplementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.sf.kxml:kxml2:2.3.0")           // XmlPullParser on the JVM (Android ships its own)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
