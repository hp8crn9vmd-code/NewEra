plugins { id("com.android.library") }

android {
    namespace = "com.newera.launcher"
    compileSdk = 37
    defaultConfig { minSdk = 33 }
    // The app and this module share one set of resource names.
    resourcePrefix = "nl_"
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(project(":desktop-panel-sdk"))
    testImplementation("junit:junit:4.13.2")
    // In unit tests android.jar is stubs, the weather answers need the real org.json.
    testImplementation("org.json:json:20240303")
}
