plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Release builds must be signed; Debug builds use Android's automatically generated
// debug key and never need the private release keystore.
val keystoreFile = rootProject.file("keystore/daftari.p12")
val keystorePassword = System.getenv("KEYSTORE_PASSWORD").orEmpty()
val signingKeyPassword = System.getenv("KEY_PASSWORD")
    ?.takeIf { it.isNotBlank() } ?: keystorePassword
val signingKeyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "daftari"
val canSign = keystoreFile.isFile && keystorePassword.isNotBlank() && signingKeyPassword.isNotBlank()
val requestsRelease = gradle.startParameter.taskNames.any {
    it.contains("release", ignoreCase = true)
}

if (requestsRelease && !canSign) {
    throw GradleException(
        "Release signing is not configured. Provide keystore/daftari.p12, " +
            "KEYSTORE_PASSWORD, and (optionally) KEY_PASSWORD/KEY_ALIAS. " +
            "Use assembleDebug for a build that does not require signing secrets."
    )
}

android {
    namespace = "com.daftari.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.daftari.app"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 8
        versionName = System.getenv("VERSION_NAME") ?: "1.4.0"
    }

    if (canSign) {
        signingConfigs {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (canSign) signingConfig = signingConfigs.getByName("release")
        }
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
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.android.gms:play-services-auth:21.2.0")
}
