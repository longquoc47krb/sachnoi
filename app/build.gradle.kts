plugins {
    alias(libs.plugins.sachnoi.android.application)
    alias(libs.plugins.sachnoi.android.compose)
    alias(libs.plugins.sachnoi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.sachnoi"

    defaultConfig {
        applicationId = "app.sachnoi"
        versionCode = 1
        versionName = "0.0.1"

        // sherpa-onnx ships x86 libs too; phones only need ARM.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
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
    implementation(project(":tts:onnx"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    androidTestImplementation(project(":feature:reader"))
    androidTestImplementation(project(":text:normalizer-vi"))
    androidTestImplementation(project(":parser:api"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.core)
}
