# Only for the build the device check runs (-Pprobe): the test APK uses these two libraries out of the app.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.startup.AppInitializer { *; }
