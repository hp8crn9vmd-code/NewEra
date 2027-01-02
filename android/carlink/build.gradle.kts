plugins { id("com.android.library") }

// The phone side of ICCOA CarLink, also spoken by BYD's DiLink. Where it comes from and what was changed: README.md.
android {
    namespace = "com.newera.carlink"
    compileSdk = 37
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The app asks for the permissions before it starts a search or a connection: see CarLinkLauncher.
    lint { disable += "MissingPermission" }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // The protocol names its ports itself, and the tests of whole connections listen on them: one after the other.
        unitTests.all { it.maxParallelForks = 1 }
    }
}

// The tests drive whole connections against the head unit of the emulator, which is plain Java.
val headUnitForTests = tasks.register<Sync>("headUnitForTests") {
    from("../../emulator/app/src/main/java") { include("com/newera/emulator/iccoa/**") }
    into(layout.buildDirectory.dir("generated/headUnitForTests"))
}
// Without the type of a library's source set, which this version of the plugin names wrongly.
((android.sourceSets as NamedDomainObjectContainer<*>).getByName("test") as com.android.build.api.dsl.AndroidSourceSet)
    .java.directories.add(headUnitForTests.get().destinationDir.path)
tasks.named("preBuild") { dependsOn(headUnitForTests) }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    // android.jar only has stubs in unit tests; the messages need the real org.json.
    testImplementation("org.json:json:20240303")
    // A second implementation reads and writes the messages, so that the tests don't only compare NewEra with itself.
    testImplementation("com.google.protobuf:protobuf-java:3.25.5")
}
