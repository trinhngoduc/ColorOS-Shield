plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val fixedKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val fixedKeystoreFile = fixedKeystorePath?.let { file(it) }?.takeIf { it.exists() }
val fixedKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val fixedKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val fixedKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val hasFixedSigning = fixedKeystoreFile != null &&
    !fixedKeystorePassword.isNullOrBlank() &&
    !fixedKeyAlias.isNullOrBlank() &&
    !fixedKeyPassword.isNullOrBlank()

val ciVersionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull()?.coerceAtLeast(4) ?: 4
val ciVersionName = System.getenv("APP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "3.1.0"

android {
    namespace = "com.coloros.shield"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.coloros.shield"
        minSdk = 26
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = ciVersionName
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasFixedSigning) {
            create("fixed") {
                storeFile = fixedKeystoreFile
                storePassword = fixedKeystorePassword
                keyAlias = fixedKeyAlias
                keyPassword = fixedKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasFixedSigning) {
                signingConfig = signingConfigs.getByName("fixed")
            }
        }
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    testImplementation("junit:junit:4.13.2")
}
