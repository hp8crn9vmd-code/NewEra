plugins { id("com.android.application") }
android {
 namespace = "com.newera.adslab"
 compileSdk = 37
 defaultConfig { applicationId = "com.newera.app"; minSdk = 33; targetSdk = 37; versionCode = 86; versionName = "0.0.30-lab-sdk6" }
 signingConfigs { create("release") { storeFile = file(System.getenv("SIGNING_STORE_FILE") ?: "unused.jks"); storePassword = System.getenv("SIGNING_STORE_PASSWORD"); keyAlias = System.getenv("SIGNING_KEY_ALIAS"); keyPassword = System.getenv("SIGNING_KEY_PASSWORD") } }
 buildTypes { release { signingConfig = signingConfigs.getByName("release"); isMinifyEnabled = false } }
}
dependencies { implementation("com.startapp:inapp-sdk:6.0.0") }
