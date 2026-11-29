plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

dependencies {
    api(project(":parser:api"))
    // DOCX is XML inside a zip; jsoup's XML parser is already in the app for EPUB and MOBI.
    implementation(libs.jsoup)

    testImplementation(libs.kotlinx.coroutines.core)
}

tasks.test {
    // Optional corpus test over testdata/books (skipped when the folder is absent, e.g. on CI).
    systemProperty("testdata.dir", rootProject.file("testdata/books").absolutePath)
    testLogging { showStandardStreams = true }
}
