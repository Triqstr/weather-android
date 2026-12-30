plugins {
    id("com.android.application") version "9.5.3"
}

android {
    namespace = "io.github.triqstr.weather"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.triqstr.weather"
        minSdk = 29      // Android 10
        targetSdk = 36
        versionCode = 7
        versionName = "1.0.0"
    }
}

dependencies {
    // Used only by the tests. The app itself needs no extra libraries.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
