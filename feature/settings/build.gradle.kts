plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":tts:system"))
    implementation(project(":tts:onnx"))
    implementation(project(":text:normalizer-vi"))
    implementation(project(":feature:player"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
}
