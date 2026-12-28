import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingProps = Properties()
val signingFile = rootProject.file("signing/signing.properties")
if (signingFile.exists()) {
    signingFile.inputStream().use { signingProps.load(it) }
}

val buildVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val baseVersionName = rootProject.file("VERSION")
    .takeIf { it.exists() }
    ?.readText()
    ?.trim()
    ?.ifBlank { null }
    ?: "0.1.0"

android {
    namespace = "com.arafat125ar.floating"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.arafat125ar.floating"
        minSdk = 26
        targetSdk = 36
        versionCode = buildVersionCode
        versionName = baseVersionName
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(signingProps.getProperty("storeFile", "signing/release.keystore"))
            storePassword = signingProps.getProperty("storePassword", "")
            keyAlias = signingProps.getProperty("keyAlias", "floating")
            keyPassword = signingProps.getProperty("keyPassword", "")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    // Only used for document-start JavaScript in the temporary YouTube diagnostic build.
    implementation("androidx.webkit:webkit:1.12.1")
}
