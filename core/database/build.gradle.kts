plugins {
    alias(libs.plugins.sachnoi.android.library)
    alias(libs.plugins.sachnoi.android.room)
    alias(libs.plugins.sachnoi.hilt)
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
