# ==============================================================================
# R8 Full Mode Configuration for com.calc.pvt
# Ultra-compact, anti-reverse-engineering release shrink/obfuscation rules.
# SourceFile & LineNumberTable are omitted to strip debug line/file metadata.
# ==============================================================================

-repackageclasses
-allowaccessmodification
-mergeinterfacesaggressively
-optimizationpasses 5

-obfuscationdictionary obfuscation-dict.txt
-classobfuscationdictionary obfuscation-dict.txt
-packageobfuscationdictionary obfuscation-dict.txt

# Strip diagnostic logging calls completely in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
}

# Preserve custom Views instantiated by XML layout inflation
-keepclassmembers class com.calc.pvt.tools.SplitBarView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keepclassmembers class com.calc.pvt.tools.BmiSpectrumBarView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Preserve ViewBinding static bind/inflate entry points
-keepclassmembers class * implements androidx.viewbinding.ViewBinding {
    public static * bind(android.view.View);
    public static * inflate(android.view.LayoutInflater);
    public static * inflate(android.view.LayoutInflater, android.view.ViewGroup, boolean);
}

# Preserve Parcelable CREATOR fields only where implemented
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
