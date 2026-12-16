# kotlinx.serialization: keep generated serializers for record payloads and API types.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class tieplate.**$$serializer { *; }
-keepclassmembers class tieplate.** { *** Companion; }
-keepclasseswithmembers class tieplate.** { kotlinx.serialization.KSerializer serializer(...); }

# Bouncy Castle Ed25519 (lightweight API) is reached directly; keep it whole so signatures never break.
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.math.ec.rfc7748.** { *; }
-keep class org.bouncycastle.math.ec.rfc8032.** { *; }
-dontwarn org.bouncycastle.**

# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
