# Portable Den release (R8 full mode). Most libraries ship their own rules (Room, Compose,
# coroutines, AndroidX). These cover what is ours and is reached by name.

# --- JNI: the native side looks NativeBridge up by name and binds natives with
#     RegisterNatives (also kept by :emubridge's consumer-rules.pro; repeated here on purpose).
-keep class com.quillandcell.portableden.bridge.NativeBridge { native <methods>; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# --- Room: the generated AppDatabase_Impl is found by name at runtime.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# --- Enums stored by name (Room columns, SharedPreferences, controller/touch profile
#     strings, backup manifest). valueOf()/name must keep matching what's on disk.
-keepclassmembers enum com.quillandcell.portableden.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# commons-compress: optional codecs we don't ship, and desktop-only helpers.
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn java.lang.management.**
-dontwarn javax.management.**

# Strip verbose/debug logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# --- JNI: native code calls SafVfs and ChdDisc methods by name.
-keep class com.quillandcell.portableden.bridge.** { *; }
