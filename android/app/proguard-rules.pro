# The release build leaves out what nothing uses. Names stay as they are, so a log from a phone can be read.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# NewEra itself and the two protocol libraries stay whole. Much of NewEra is started by name: by Android, by the shell
# (app_process), by Shizuku and through hidden interfaces, and its size is small.
-keep class com.headswap.desk.** { *; }
-keep class com.newera.** { *; }
-keep class ru.drivedeck.** { *; }
-keep class carlife.** { *; }
-keep class carlinkpro.** { *; }
-keep class org.aionlink.** { *; }

# Wireless activation (Kadb). Its certificate comes from the Bouncy Castle provider, which finds its parts by name and
# leaves out what is not there: X.509 certificates and RSA keys are all that Kadb asks for.
-keep class com.flyfishxu.kadb.** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.X509$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.RSA$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.x509.** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.rsa.** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA*$Mappings { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
