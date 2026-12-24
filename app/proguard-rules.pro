# Release-build rules for R8. Libraries bring their own rules (MapLibre, Play services, AndroidX);
# these cover what reflection or native code in Cruise itself needs.

# Keep line numbers in crash reports (Play Console un-shortens names with the mapping file).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# MapLibre calls into Java from its native renderer.
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
