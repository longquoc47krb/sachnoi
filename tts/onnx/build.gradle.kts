plugins {
    alias(libs.plugins.sachnoi.android.library)
}

// sherpa-onnx AAR (k2-fsa/sherpa-onnx GitHub Releases) is added in Phase 0 week 3.
dependencies {
    api(project(":tts:api"))
    implementation(project(":core:common"))
}
