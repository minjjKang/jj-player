plugins {
    id("com.android.application") version "8.13.2"
}

android {
    namespace = "dev.jj.seekprobe"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.jj.seekprobe"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
}
