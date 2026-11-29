# sherpa-onnx calls into Kotlin classes from JNI by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# It also calls the progress callback passed to generateWithConfigAndCallback by its exact JNI
# signature, invoke([F)Ljava/lang/Integer; : keep that method on every lambda/class that has it
# (R8 would otherwise rename it or merge it into the generic bridge, and synthesis aborts).
-keepclassmembers class * {
    public java.lang.Integer invoke(float[]);
}
