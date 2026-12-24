# Nodo's release build for Google Play: R8 shrinks and optimises everything else.

# The components the manifest names. AAPT keeps these already; stating them here means a rename in
# code can't quietly strip one.
-keep class com.cerniera.nodo.** extends android.app.Activity { <init>(); }
-keep class com.cerniera.nodo.** extends android.app.Application { <init>(); }
-keep class com.cerniera.nodo.** extends android.content.BroadcastReceiver { <init>(); }
-keep class com.cerniera.nodo.** extends android.content.ContentProvider { <init>(); }

# Finishes and the like are saved by name and read back by it
-keepclassmembers enum com.cerniera.nodo.** { *; }
-keepclassmembers enum com.cerniera.kit.** { *; }

# Verbose and debug logging never ships to Play. Warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Crash reports read better with line numbers; the source file name itself is hidden.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
