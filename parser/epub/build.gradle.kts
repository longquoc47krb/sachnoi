plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

dependencies {
    api(project(":parser:api"))
    implementation(libs.jsoup)

    testImplementation(project(":text:normalizer-vi"))
    testImplementation(libs.kotlinx.coroutines.core)
}

tasks.test {
    // Optional corpus test over testdata/books (skipped when the folder is absent, e.g. on CI).
    systemProperty("testdata.dir", rootProject.file("testdata/books").absolutePath)
    testLogging { showStandardStreams = true }
}
