plugins {
    id("com.android.application")
}

android {
    namespace = "com.headswap.desk.adcheck"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.headswap.desk.adcheck"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.startapp:inapp-sdk:5.5.2")
}
