import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dataguard.vault"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.dataguard.vault"
        minSdk = 26          // Android 8.0: StrongBox / modern Keystore available
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"
    }

    // Release signing. Credentials live in keystore.properties, which git ignores.
    // Without that file, release builds are unsigned.
    val signing = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
    }
    if (!signing.isEmpty) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(signing.getProperty("RELEASE_STORE_FILE"))
            storePassword = signing.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = signing.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = signing.getProperty("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")

    // Jetpack Compose (BOM keeps versions aligned)
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    // Biometric prompt (fingerprint / face), backward compatible
    implementation("androidx.biometric:biometric:1.1.0")
    // biometric pulls in fragment 1.2.5, which crashes on pickers and permission requests.
    implementation("androidx.fragment:fragment-ktx:1.8.3")

    // org.json is bundled with Android, so vault records are serialized with it
    // (no extra serialization plugin needed).

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // the Android one is a stub in unit tests
}
