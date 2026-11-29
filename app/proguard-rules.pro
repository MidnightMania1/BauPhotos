# R8 rules for the release build. Most libraries (Room, WorkManager, OkHttp, kotlinx.serialization, Compose)
# ship their own rules; MSAL uses reflection (Gson, Nimbus JOSE) and needs explicit keeps.

-keep class com.microsoft.identity.** { *; }
-keep class com.nimbusds.** { *; }
-keep class net.minidev.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod

-dontwarn com.microsoft.identity.**
-dontwarn com.microsoft.device.display.**
-dontwarn com.nimbusds.**
-dontwarn net.minidev.**
-dontwarn com.google.crypto.tink.**
-dontwarn edu.umd.cs.findbugs.annotations.**
-dontwarn io.opentelemetry.**
-dontwarn javax.annotation.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
