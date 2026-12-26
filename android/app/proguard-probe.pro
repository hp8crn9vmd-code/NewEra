# Only for the build the device check runs (-Pprobe): the test APK uses these parts of libraries out of the app.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.startup.AppInitializer { *; }
-keep class com.unity3d.mediation.LevelPlayInitRequest* { *; }
