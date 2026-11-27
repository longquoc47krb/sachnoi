plugins {
    alias(libs.plugins.sachnoi.android.library)
}

dependencies {
    implementation(project(":parser:api"))
    implementation(libs.pdfbox.android)
}
