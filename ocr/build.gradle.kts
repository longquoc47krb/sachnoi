plugins {
    alias(libs.plugins.sachnoi.android.library)
}

android {
    // On-device accuracy test pages (testdata is not in git; the folder is empty on CI).
    sourceSets["androidTest"].assets.directories.add(
        layout.buildDirectory
            .dir("testpdf")
            .get()
            .asFile.path,
    )
}

val copyTestPdfs =
    tasks.register<Copy>("copyTestPdfs") {
        from(rootProject.file("testdata/books/pdf")) {
            include("01-tatden-vi-text.pdf", "03-phepvesinh-vi-scan.pdf")
        }
        into(layout.buildDirectory.dir("testpdf"))
    }
tasks
    .matching {
        it.name.startsWith("merge") && it.name.contains("AndroidTestAssets")
    }.configureEach { dependsOn(copyTestPdfs) }

dependencies {
    implementation(libs.tesseract4android)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(project(":parser:pdf"))
}
