# LENSORA - ProGuard/R8 rules

# LiteRT (org.tensorflow.lite.* / com.google.ai.edge.litert.*) uses reflection.
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**

# Keep model loading entry points
-keepclassmembers class * { @com.google.ai.edge.litert.UsedByReflection <methods>; }

# Keep PDF/Canvas usages
-keep class android.graphics.pdf.** { *; }
