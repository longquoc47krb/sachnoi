plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    implementation(project(":tts:onnx"))
    implementation(project(":feature:player"))
    implementation(project(":tts:system"))
    implementation(project(":core:data"))
    implementation(project(":text:normalizer-vi"))
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
}
