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
        versionCode = 1
        versionName = "0.1.0"
    }

    // Release signing. Credentials are read from Gradle properties / env vars so
    // no keystore path or password is ever committed. Provide them with -P flags
    // or a local (git-ignored) keystore.properties; without them, release builds
    // are produced unsigned.
    val keystorePath = (project.findProperty("RELEASE_STORE_FILE") as String?)
        ?: System.getenv("DATAGUARD_STORE_FILE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = (project.findProperty("RELEASE_STORE_PASSWORD") as String?)
                    ?: System.getenv("DATAGUARD_STORE_PASSWORD")
                keyAlias = (project.findProperty("RELEASE_KEY_ALIAS") as String?)
                    ?: System.getenv("DATAGUARD_KEY_ALIAS")
                keyPassword = (project.findProperty("RELEASE_KEY_PASSWORD") as String?)
                    ?: System.getenv("DATAGUARD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    implementation("androidx.navigation:navigation-compose:2.8.1")

    // Biometric prompt (fingerprint / face), backward compatible
    implementation("androidx.biometric:biometric:1.1.0")

    // org.json is bundled with Android, so vault records are serialized with it
    // (no extra serialization plugin needed).

    testImplementation("junit:junit:4.13.2")
}
