# R8 rules for the release build (library rules come with each library; these cover the gaps).

# pdfbox-android decodes JPEG 2000 images with an optional library we do not ship (text only).
-dontwarn com.gemalto.jp2.**

# Tesseract4Android has no consumer rules; its native code reads TessBaseAPI fields and calls
# its progress callback by name.
-keep class com.googlecode.tesseract.android.** { *; }

# No verbose/debug/info logging in release; warnings and errors stay for crash reports.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
