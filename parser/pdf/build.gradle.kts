plugins {
    alias(libs.plugins.sachnoi.android.library)
}

dependencies {
    implementation(project(":parser:api"))
    implementation(libs.pdfbox.android)
}

dependencies {
    testImplementation(libs.pdfbox.desktop)
}

tasks.withType<Test>().configureEach {
    // Optional corpus test over testdata/books (skipped when the folder is absent, e.g. on CI).
    systemProperty("testdata.dir", rootProject.file("testdata/books").absolutePath)
    testLogging { showStandardStreams = true }
}
