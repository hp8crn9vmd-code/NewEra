plugins { id("com.android.application") }
android {
    namespace = "com.newera.startioprobe"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.newera.startioprobe"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
}
dependencies { implementation("com.startapp:inapp-sdk:5.5.2") }
