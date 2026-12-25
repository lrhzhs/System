# Strip all android.util.Log calls from release builds so nothing leaks via logcat.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static boolean isLoggable(...);
}

# Readable crash reports: keep names and line numbers. Unused code is still removed.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
