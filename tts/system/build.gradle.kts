plugins {
    alias(libs.plugins.sachnoi.android.library)
}

dependencies {
    api(project(":tts:api"))
    implementation(project(":core:common"))
}
