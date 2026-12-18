import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The head-unit authentication key is never committed. CI passes the repository secret MY as
// CARLIFE_HU_AUTH_KEY; NewEraApp installs it with HuAuth.configure before any session starts.
val authKey: String = System.getenv("CARLIFE_HU_AUTH_KEY")?.trim().orEmpty()
val authKeyField: String = Base64.getEncoder().encodeToString(authKey.toByteArray())

android {
    namespace = "newera.desk"
    compileSdk = 35
    defaultConfig {
        applicationId = "newera.desk"
        minSdk = 29
        targetSdk = 35
        versionCode = providers.gradleProperty("VERSION_CODE").get().toInt()
        versionName = providers.gradleProperty("VERSION_NAME").get()
        buildConfigField("String", "HU_AUTH_KEY_BASE64", "\"$authKeyField\"")
        buildConfigField("String", "CARLIFE_SDK_VERSION", "\"${providers.gradleProperty("CARLIFE_SDK_VERSION").get()}\"")
    }
    buildFeatures {
        buildConfig = true
        aidl = true
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Debug-signed so CI output installs; use your own signing config for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation("com.github.hp8crn9vmd-code.CarLifeProtocolSDK:carlife-sdk:${providers.gradleProperty("CARLIFE_SDK_VERSION").get()}")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    testImplementation("junit:junit:4.13.2")
}
