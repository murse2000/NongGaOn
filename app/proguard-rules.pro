# Gson reflection keep rules (서버 API DTO)
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.nonggaon.app.data.remote.** { *; }
-keep class com.nonggaon.app.update.** { *; }
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**
