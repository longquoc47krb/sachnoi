# R8 rules for the release build (library rules come with each library; these cover the gaps).

# pdfbox-android decodes JPEG 2000 images with an optional library we do not ship (text only).
-dontwarn com.gemalto.jp2.**

# Tesseract4Android has no consumer rules; its native code reads TessBaseAPI fields and calls
# its progress callback by name.
-keep class com.googlecode.tesseract.android.** { *; }

# NewPipeExtractor (background music): runs YouTube's player JavaScript with Rhino, which loads
# classes by name. Rules from its README.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# Rhino's desktop-only parts (JSR-223 script engine, JavaBeans JSON, invokedynamic linker) refer to
# classes Android does not have; NewPipe never uses them.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# No verbose/debug/info logging in release; warnings and errors stay for crash reports.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
