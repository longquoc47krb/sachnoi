plugins {
    alias(libs.plugins.sachnoi.jvm.library)
}

tasks.test {
    // PronunciationDiagnosticsTest: -Dpron.text="…" prints how that text is phonemized.
    systemProperty("pron.text", System.getProperty("pron.text") ?: "")
    systemProperty("pron.file", System.getProperty("pron.file") ?: "")
    testLogging.showStandardStreams = System.getProperty("pron.text") != null || System.getProperty("pron.file") != null
}
