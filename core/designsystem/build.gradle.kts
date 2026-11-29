plugins {
    alias(libs.plugins.sachnoi.android.library)
    alias(libs.plugins.sachnoi.android.compose)
}

dependencies {
    // Icons for the whole app; R8 keeps only the ones used in release.
    api(libs.androidx.compose.material.icons)
}
