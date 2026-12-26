# The test APK of the probes: whole and readable. Everything it uses out of the app is in the app.
-dontobfuscate
-dontoptimize
-keep class com.headswap.desk.** { *; }
-dontwarn **
