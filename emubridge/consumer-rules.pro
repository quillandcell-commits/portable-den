# JNI: methods are bound by name with RegisterNatives.
-keep class com.quillandcell.portableden.bridge.NativeBridge { native <methods>; }
# .7z reader: JNI functions are found by their Java_..._SevenZip_* symbol names.
-keep class com.quillandcell.portableden.bridge.SevenZip { native <methods>; }

# --- JNI: native code calls SafVfs and ChdDisc methods by name.
-keep class com.quillandcell.portableden.bridge.** { *; }
