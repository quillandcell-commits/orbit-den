# JNI entry points are looked up by name from liborbitbridge.so
-keep class com.quillandcell.orbitden.core.NativeBridge { native <methods>; }
-keepclasseswithmembernames class * { native <methods>; }
# Called from native code (jni_vfs.cpp) by name
-keep class com.quillandcell.orbitden.core.SafVfs {
    public static int openFd(java.lang.String, boolean);
    public static long[] stat(java.lang.String);
}

# Enum names are persisted (Room: game_settings.controller_type / shader, discs.format;
# SharedPreferences: aspect) and read back with valueOf(): keep the constant names stable.
-keepclassmembers enum com.quillandcell.orbitden.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# commons-compress: optional codecs and tooling we don't ship (zstd, brotli, OSGi, ASM...).
# Only the 7z reader (with xz for LZMA/LZMA2) is used.
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn org.apache.commons.compress.harmony.**
-dontwarn java.lang.invoke.MethodHandleProxies
-keep class org.tukaani.xz.** { *; }
