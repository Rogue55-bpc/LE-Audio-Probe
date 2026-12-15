plugins {
    id("com.android.application")
}

android {
    namespace = "com.rogue55.leaudioprobe"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rogue55.leaudioprobe.filtered"
        minSdk = 31
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
