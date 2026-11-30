plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    api(project(":tts:api"))
    implementation(project(":tts:system"))
    implementation(project(":tts:onnx"))
    implementation(project(":core:data"))
    api(project(":audio:cache"))
    implementation(libs.androidx.work.runtime)
    implementation(project(":text:normalizer-vi"))
    implementation(project(":text:phonemizer-vi"))
    implementation(project(":text:english-vi"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.guava)
    api(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.newpipe.extractor)
}
