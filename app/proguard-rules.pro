# JSON is parsed explicitly; no reflective application models.
# LibVLC JNI looks up Java classes, fields and callbacks by name.
-keep class org.videolan.libvlc.** { *; }
