plugins {
    id("com.android.application")
}

android {
    namespace = "dev.watchvoice"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.watchvoice"
        minSdk = 33
        targetSdk = 35
        versionCode = 19
        versionName = "0.19"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Keep debug test installs separate from the existing Watch Voice package when requested.
    val sideBySide = providers.gradleProperty("wristspanSideBySide").orNull == "true"
    if (sideBySide) {
        buildTypes.getByName("debug") {
            applicationIdSuffix = ".wristspan"
        }
    }

    // A public build can coexist with both legacy and developer installs.
    buildTypes.getByName("release") {
        applicationIdSuffix = ".wristspan.release"
    }

    val localKeystore = providers.environmentVariable("WATCH_VOICE_KEYSTORE").orNull
    if (localKeystore != null) {
        val existing = file(localKeystore)
        require(existing.isFile) { "WATCH_VOICE_KEYSTORE must point to an existing keystore" }
        signingConfigs.getByName("debug") {
            storeFile = existing
            storePassword = providers.environmentVariable("WATCH_VOICE_STORE_PASSWORD").orNull ?: "android"
            keyAlias = providers.environmentVariable("WATCH_VOICE_KEY_ALIAS").orNull ?: "androiddebugkey"
            keyPassword = providers.environmentVariable("WATCH_VOICE_KEY_PASSWORD").orNull ?: "android"
        }
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Android supplies org.json at runtime; this implements it for JVM-only tests.
    testImplementation("org.json:json:20250517")
}
