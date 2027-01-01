# Keep OSMDroid classes intact if minification is later enabled
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Moshi (reflection via KotlinJsonAdapterFactory)
-keep class com.personal.runtracker.model.** { *; }
-keepattributes Signature, *Annotation*
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <fields>;
}
-dontwarn okio.**
