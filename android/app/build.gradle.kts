import java.security.MessageDigest
import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
}

// Release key lives outside the project: %USERPROFILE%\.android-keys\headswap-release.properties
val releaseProps = Properties().apply {
    val f = file("${System.getProperty("user.home")}/.android-keys/headswap-release.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.headswap.desk"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.newera.app"
        minSdk = 33
        targetSdk = 37
        testInstrumentationRunner = "com.headswap.desk.qa.CompatibilityProbe"
        versionCode = 125
        versionName = "0.0.69"
        // Wireless CarLife uses the same desktop source and channel protocol as USB.
        buildConfigField("boolean", "WIRELESS_BETA", "true")
        // Devices with Android 13 or later: ARM, and x86_64 for tablets with it and the emulator of Android Studio.
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        // Head-unit RSA key for CarLife authentication: never committed. CI passes the repository secret MY as
        // CARLIFE_HU_AUTH_KEY; HeadUnitKey installs it with HuAuth.configure before the first session.
        val huAuthKey = System.getenv("CARLIFE_HU_AUTH_KEY")?.trim().orEmpty()
        buildConfigField("String", "HU_AUTH_KEY_BASE64",
            "\"${Base64.getEncoder().encodeToString(huAuthKey.toByteArray())}\"")
    }

    buildFeatures {
        buildConfig = true
        aidl = true
    }

    // The app is in English only: leave out the translations that libraries bring along.
    androidResources {
        localeFilters += "en"
    }

    // Both APKs use the same pixels-to-dp calculation for their application windows.
    sourceSets.getByName("main").java.srcDir(rootProject.file("../tools/drivedeck-companion/shared"))

    packaging {
        // Preserve the notices shipped by each Bouncy Castle module used by Kadb.
        resources.merges += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md")
    }

    signingConfigs {
        // CI: keystore decoded from secrets into SIGNING_STORE_FILE (see .github/workflows/ci.yml).
        val envStore = System.getenv("SIGNING_STORE_FILE").orEmpty()
        if (envStore.isNotBlank() && file(envStore).exists()) {
            create("release") {
                storeFile = file(envStore)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        } else if (releaseProps.isNotEmpty()) {
            create("release") {
                storeFile = file(releaseProps.getProperty("storeFile"))
                storePassword = releaseProps.getProperty("storePassword")
                keyAlias = releaseProps.getProperty("keyAlias")
                keyPassword = releaseProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Activation reaches its private files through ShellBridgeProvider (shell UID only),
            // so the release does not need run-as.
            isDebuggable = false
            // Leaves out the unused parts of the libraries, nothing of NewEra itself: see proguard-rules.pro.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            // -Pprobe: the same release for the probes of tools/qa/device_check.py, signed like their test APK.
            if (providers.gradleProperty("probe").isPresent) {
                proguardFile("proguard-probe.pro")
                testProguardFile("proguard-test.pro")
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Runs with every change. What is left out here is meant to be so in this app; an error ends the build.
    lint {
        disable += setOf(
            "UseKtx", "SetTextI18n", // Plain Android calls, and an interface in English only.
            "PrivateApi", "BatteryLife", // What the activation is made of. Each place has a way out for a phone without it.
            "RtlHardcoded", "ViewConstructor", // The car's left is its left in every language, and no page is built from XML.
            "AppBundleLocaleChanges", "GradleDependency", "TrustAllX509TrustManager") // No bundle; versions are chosen by hand; kadb trusts the phone itself.
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Several at once: the tests are independent of each other, and most of them wait for one core.
        unitTests.all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1) }
    }
    // The probes run against the release too. Built with it, their APK has no class of its own that hides one of the app.
    if (providers.gradleProperty("probe").isPresent) testBuildType = "release"
}

val carLinkProFile = layout.projectDirectory.file("libs/carlinkpro-0.1.1.aar")

/** The library is a binary in this repository: only the exact file of the published release may be built in. */
abstract class VerifyDigest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val file: RegularFileProperty

    @get:Input
    abstract val sha256: Property<String>

    @TaskAction
    fun verify() {
        val target = file.get().asFile
        val actual = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (actual != sha256.get()) throw GradleException("${target.name}: SHA-256 is $actual, expected ${sha256.get()}")
    }
}

val verifyCarLinkPro = tasks.register<VerifyDigest>("verifyCarLinkPro") {
    file.set(carLinkProFile)
    sha256.set("9412f7fad7b0c2835ec4abcfcc0aa3261a6e8243e81638481dcf24e61555450d")
}
tasks.named("preBuild") { dependsOn(verifyCarLinkPro) }

// The CarLink tests drive a whole connection against the head unit of the emulator, which is plain Java.
val headUnitForTests = tasks.register<Sync>("headUnitForTests") {
    from("../../emulator/app/src/main/java") { include("com/newera/emulator/iccoa/**") }
    into(layout.buildDirectory.dir("generated/headUnitForTests"))
}
android.sourceSets.getByName("test").java.srcDir(headUnitForTests.get().destinationDir)
tasks.named("preBuild") { dependsOn(headUnitForTests) }

dependencies {
    implementation(project(":desktop-panel-sdk"))
    // NewEra Launcher, the second built-in car screen.
    implementation(project(":launcher"))
    // Ads on the phone: Unity LevelPlay with its own network, Unity Ads and InMobi. See reserve/PhoneAds.kt. A network that
    // is only switched on in the dashboard shows nothing: its adapter has to be part of the app.
    implementation("com.unity3d.ads-mediation:mediation-sdk:9.8.0")
    implementation("com.unity3d.ads-mediation:unityads-adapter:5.17.0")
    implementation("com.unity3d.ads:unity-ads:4.22.0")
    implementation("com.unity3d.ads-mediation:inmobi-adapter:5.14.0")
    implementation("com.inmobi.monetization:inmobi-ads-kotlin:11.6.0")
    // The packages above accept any later version of these two; a release must not change by itself.
    implementation("com.unity3d.ads-mediation:adquality-sdk") { version { strictly("9.13.0") } }
    implementation("com.unity3d.coherence:coherencelib") { version { strictly("0.3.0") } }
    implementation("androidx.startup:startup-runtime:1.1.1")
    // Android compiles NewEra by baseline-prof.txt. The 1.3.0 that the ad libraries bring does nothing from Android 14 on.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.google.android.gms:play-services-appset:16.0.2")
    implementation("com.google.android.gms:play-services-ads-identifier:18.2.0")
    implementation("androidx.core:core:1.7.0") // FileProvider for verified component APKs
    implementation("androidx.annotation:annotation:1.8.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 2.1.5 keeps the transport alive when a not-yet-listening scrcpy socket rejects OPEN.
    implementation("com.flyfishxu:kadb:2.1.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // CarLife protocol: framing, messages, handshake, head-unit authentication, encryption and transports.
    implementation("com.github.hp8crn9vmd-code.CarLifeProtocolSDK:carlife-engine:v1.1.0")
    // CarLink (ICCOA) phone side, experimental: the self-contained file of the CarLinkPro 0.1.1 release, engine
    // included. verifyCarLinkPro checks its digest before every build; docs/CARLINK.md explains how to update it.
    implementation(files(carLinkProFile))
    testImplementation("junit:junit:4.13.2")
    // In unit tests android.jar is stubs (isReturnDefaultValues), the update check needs the real org.json
    testImplementation("org.json:json:20240303")
}
