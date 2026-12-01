plugins {
    alias(libs.plugins.sachnoi.android.library)
    alias(libs.plugins.sachnoi.hilt)
}

dependencies {
    api(project(":core:model"))
    api(project(":parser:api"))
    implementation(project(":core:common"))
    implementation(project(":core:database"))
    implementation(project(":parser:epub"))
    implementation(project(":parser:pdf"))
    implementation(project(":parser:mobi"))
    implementation(project(":parser:txt-docx-fb2"))
    api(project(":text:normalizer-vi"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(project(":ocr"))

    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    // BackupManager flushes and closes the database before a backup or a restore.
    implementation(libs.androidx.room.runtime)
    androidTestImplementation(libs.androidx.room.runtime)
}
