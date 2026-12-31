import java.util.Properties

plugins {
    id("com.android.application") version "9.5.3"
}

// The signing key proves that updates really come from us. It is kept outside this
// project, and keystore.properties (never shared) says where it is.
val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "io.github.triqstr.weather"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.triqstr.weather"
        minSdk = 29      // Android 10
        targetSdk = 36
        versionCode = 9
        versionName = "1.0.2"
    }

    if (signing.containsKey("storeFile")) {
        signingConfigs {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("password")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("password")
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    // Used only by the tests. The app itself needs no extra libraries.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
