import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Scan server the app talks to by default. The emulator reaches the PC at 10.0.2.2; for a phone put
// spacewise.serverUrl=https://<your-pc>.<tailnet>.ts.net:8443/ into local.properties (git-ignored).
// It can also be changed in the app (••• → Server address).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val defaultServerUrl: String = localProps.getProperty("spacewise.serverUrl") ?: "http://10.0.2.2:8787/"

android {
    namespace = "dk.sdu.eit.furnituremeasure"
    compileSdk = 36

    defaultConfig {
        applicationId = "dk.sdu.eit.furnituremeasure"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.2"
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"" + defaultServerUrl + "\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.activity:activity-ktx:1.12.4")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.ar:core:1.57.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
