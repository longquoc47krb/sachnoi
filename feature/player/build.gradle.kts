plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    api(project(":tts:api"))
    implementation(project(":tts:system"))
    implementation(project(":tts:onnx"))
    implementation(project(":core:data"))
    implementation(project(":text:normalizer-vi"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.guava)
    api(libs.androidx.media3.session)
}
