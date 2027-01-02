# Only for the build the device check runs (-Pprobe): the test APK uses these parts of libraries out of the app.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.startup.AppInitializer { *; }
-keep class androidx.work.WorkManager { *; }
-keep class androidx.work.Operation { *; }
-keep class com.unity3d.mediation.LevelPlay* { *; }
-keep class com.unity3d.mediation.rewarded.LevelPlay* { *; }
-keep class com.unity3d.mediation.banner.LevelPlay* { *; }
-keep class com.unity3d.mediation.interstitial.LevelPlay* { *; }
