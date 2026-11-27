plugins {
    alias(libs.plugins.sachnoi.android.application)
    alias(libs.plugins.sachnoi.android.compose)
    alias(libs.plugins.sachnoi.hilt)
}

android {
    namespace = "app.sachnoi"

    defaultConfig {
        applicationId = "app.sachnoi"
        versionCode = 1
        versionName = "0.0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:player"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:voices"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
}
