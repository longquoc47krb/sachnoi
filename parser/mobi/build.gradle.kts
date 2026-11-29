plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

// MOBI 6 / KF8 (AZW3) reader in pure Kotlin: no NDK, no libmobi (see phase-3 notes).
dependencies {
    api(project(":parser:api"))
    // HTML → text (HtmlText) is shared with the EPUB parser.
    implementation(project(":parser:epub"))
    implementation(libs.jsoup)

    testImplementation(libs.kotlinx.coroutines.core)
}

tasks.test {
    // Optional corpus test over testdata/books (skipped when the folder is absent, e.g. on CI).
    systemProperty("testdata.dir", rootProject.file("testdata/books").absolutePath)
    testLogging { showStandardStreams = true }
}
