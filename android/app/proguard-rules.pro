# R8 rules for the release build.

# Looked up by name from native code (android_main.cpp): storageAccess() and the sTouch*, sPaused, sFrames and
# sPadActivity fields of GameActivity.
-keep class com.dsr.volyre.vision.GameActivity {
    public static *;
}

# Loaded by name through the class loader and bound with RegisterNatives (software keyboard dialog).
-keep class com.dsr.volyre.vision.TextInput {
    *;
}

# Activities and the NativeActivity subclass are referenced by the manifest.
-keep public class * extends android.app.Activity

# Any other native method keeps its name.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep line numbers for crash reports, but hide the original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
