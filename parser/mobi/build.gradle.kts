plugins {
    alias(libs.plugins.sachnoi.android.library)
}

// libmobi via NDK/JNI arrives in Phase 3.
dependencies {
    implementation(project(":parser:api"))
}
