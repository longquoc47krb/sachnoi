plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    implementation(project(":tts:system"))
    api(libs.androidx.media3.session)
}
