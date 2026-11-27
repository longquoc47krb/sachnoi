plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

dependencies {
    implementation(project(":parser:api"))
    implementation(libs.jsoup)
}
