plugins {
    alias(libs.plugins.sachnoi.android.feature)
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:common"))
    implementation(project(":ocr"))
    implementation(project(":parser:epub"))
    implementation(project(":parser:pdf"))
    implementation(project(":text:normalizer-vi"))
    implementation(project(":feature:player"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.guava)
}
