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
        versionCode = 96
        versionName = "0.0.40"
        // Wireless CarLife uses the same desktop source and channel protocol as USB.
        buildConfigField("boolean", "WIRELESS_BETA", "true")
        buildConfigField("boolean", "RESERVE_PRODUCTION_ADS", (project.findProperty("newera.reserve.productionAds") == "true").toString())
        val demoAds = project.findProperty("newera.reserve.demoAds") == "true"
        require(!demoAds || project.findProperty("newera.reserve.productionAds") != "true") { "Demo ads cannot be used in production" }
        buildConfigField("boolean", "RESERVE_DEMO_ADS", demoAds.toString())
        // Same scoped compatibility path for test and live SDK traffic; opt-out for diagnosis.
        val dnsCompat = project.findProperty("newera.reserve.dnsCompat") != "false"
        buildConfigField("boolean", "RESERVE_DNS_COMPAT", dnsCompat.toString())
        // Disable legacy remote ads in all Drive Reserve development builds.
        buildConfigField("String", "ADS_CONFIG_URL", "\"\"")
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
            // so the release no longer needs run-as. Ad SDKs report the debuggable flag with
            // every request (Start.io: "isddbg"), and paid demand skips debuggable apps.
            isDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// The connection diagnostics rules live in tools/ and are copied into the APK as assets/logdiag_rules.json
abstract class CopyLogdiagRules : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rules: RegularFileProperty

    @get:OutputDirectory
    abstract val outDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        rules.get().asFile.copyTo(File(dir, "logdiag_rules.json"), overwrite = true)
    }
}

val copyLogdiagRules = tasks.register<CopyLogdiagRules>("copyLogdiagRules") {
    rules.set(rootProject.layout.projectDirectory.file("../tools/logdiag_rules.json"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLogdiagRules, CopyLogdiagRules::outDir)
    }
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

dependencies {
    // Direct reward video integrations, no mediation: AdMob first, then InMobi, then Start.io.
    implementation("com.google.android.gms:play-services-ads:25.6.0")
    // Google's consent form; AdMob is asked for a video only when it allows ad requests.
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    implementation("com.inmobi.monetization:inmobi-ads-kotlin:11.6.0")
    // Same version InMobi uses; only to show whether the advertising ID is usable in Ad diagnostics.
    implementation("com.google.android.gms:play-services-ads-identifier:18.0.1")
    implementation("com.startapp:inapp-sdk:5.5.2")
    implementation(project(":desktop-panel-sdk"))
    // NewEra Launcher, the second built-in car screen.
    implementation(project(":launcher"))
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
    // In unit tests android.jar is stubs (isReturnDefaultValues), LogDiag needs the real org.json
    testImplementation("org.json:json:20240303")
}

// The AA head unit certificates (assets/aa/<profile>/cert.pem, key.pem) are not in git, so a fresh worktree does not
// have them. They are taken from the main checkout (the parent of the git common dir) or from HEADSWAP_AA_CERTS /
// -Pheadswap.aaCertsDir.
val syncAaCerts = tasks.register("syncAaCerts") {
    val dst = file("src/main/assets/aa")
    val root = projectDir
    val override = System.getenv("HEADSWAP_AA_CERTS") ?: (project.findProperty("headswap.aaCertsDir") as String?)
    val release = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
    doLast {
        val need = listOf("hur", "jvc").flatMap { p -> listOf("$p/cert.pem", "$p/key.pem") }
        fun missing() = need.filter { !File(dst, it).isFile }
        if (missing().isNotEmpty()) {
            val src = override?.let(::File) ?: try {
                val p = ProcessBuilder("git", "rev-parse", "--path-format=absolute", "--git-common-dir")
                    .directory(root).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                if (p.waitFor() == 0) File(out).parentFile.resolve("android/app/src/main/assets/aa") else null
            } catch (e: Exception) {
                null
            }
            if (src != null && src.canonicalFile != dst.canonicalFile) {
                for (rel in missing()) {
                    val from = File(src, rel)
                    if (from.isFile) {
                        from.copyTo(File(dst, rel), overwrite = true)
                        logger.lifecycle("syncAaCerts: $rel <- $from")
                    }
                }
            }
        }
        val left = missing()
        if (left.isNotEmpty()) {
            // in English: a Windows console in cp1251/cp866 garbles Cyrillic
            val msg = "AA head unit certs missing in $dst: ${left.joinToString()}. " +
                "Put them there or point HEADSWAP_AA_CERTS / -Pheadswap.aaCertsDir to a directory with them"
            if (release) throw GradleException(msg) else logger.warn("syncAaCerts: $msg")
        }
    }
}

// This DeX fork never opens Android Auto. Its builds must not require or copy AA keys.
