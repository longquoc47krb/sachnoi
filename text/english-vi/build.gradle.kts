plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

// English words → Vietnamese-style syllables, so a Vietnamese voice can say them.
dependencies {
    testImplementation(project(":text:phonemizer-vi"))
}

tasks.test {
    testLogging { showStandardStreams = true }
}
