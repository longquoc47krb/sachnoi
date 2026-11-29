plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

tasks.test {
    // Lets tests read testdata/ (e.g. the TTS sample text) relative to the repository root.
    workingDir = rootProject.projectDir
}
