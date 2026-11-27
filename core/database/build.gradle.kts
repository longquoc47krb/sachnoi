plugins {
    alias(libs.plugins.sachnoi.android.library)
}

// Room schema (Book, Chapter, ReadingPosition, Bookmark) arrives in Phase 1.
dependencies {
    implementation(project(":core:model"))
}
