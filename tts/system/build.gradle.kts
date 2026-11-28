plugins {
    alias(libs.plugins.sachnoi.android.library)
}

dependencies {
    api(project(":tts:api"))
    implementation(project(":core:common"))

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
