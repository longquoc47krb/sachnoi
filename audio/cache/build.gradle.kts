plugins {
    alias(libs.plugins.sachnoi.android.library)
    alias(libs.plugins.sachnoi.hilt)
}

dependencies {
    api(project(":tts:api"))
    implementation(libs.androidx.media3.common)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
