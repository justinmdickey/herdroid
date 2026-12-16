# R8 rules. Every block exists because a minified build breaks without it. After editing: build assembleRelease and run
# scripts/check-release-dex.sh. Never trust a green unit-test run.

# kotlinx.serialization: keep the generated serializers of our @Serializable classes.
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations, Exceptions
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class dev.dickey.herdroid.**$$serializer { *; }
-keepclassmembers class dev.dickey.herdroid.** { *** Companion; }
-keepclasseswithmembers class dev.dickey.herdroid.** { kotlinx.serialization.KSerializer serializer(...); }

# JSch creates ciphers, key exchanges, signatures and key generators by class name from its config table
# (Class.forName). R8 sees no caller and would strip them, which breaks the handshake only in the minified build.
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.slf4j.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn com.sun.jna.**
-dontwarn org.apache.logging.log4j.**
# BouncyCastle lightweight classes are referenced directly by JSch's bc package, never through a provider lookup.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# OkHttp optional TLS providers (updater only).
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Components the system instantiates by name from the manifest.
-keep class dev.dickey.herdroid.update.UpdateInstallReceiver { <init>(); }
-keep class dev.dickey.herdroid.notify.AlertReceiver { <init>(); }
-keep class dev.dickey.herdroid.notify.WatchService { <init>(); }

# Live terminal (ConnectBot termlib): its JNI layer finds Kotlin classes, fields and methods by name.
-keep class org.connectbot.terminal.** { *; }
-dontwarn org.connectbot.terminal.**

# Glance updates widgets through WorkManager, whose Room database is created by reflection (WorkDatabase_Impl via its
# no-arg constructor). R8 stripped it in 0.16.0 and the app crashed at launch in androidx.startup's InitializationProvider.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.impl.** extends androidx.room.RoomDatabase { *; }
