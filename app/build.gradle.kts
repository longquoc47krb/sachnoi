plugins {
    alias(libs.plugins.sachnoi.android.application)
    alias(libs.plugins.sachnoi.android.compose)
    alias(libs.plugins.sachnoi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

/** Phones only need ARM (sherpa-onnx also ships x86 libraries). */
val phoneAbis = listOf("arm64-v8a", "armeabi-v7a")

/**
 * An App Bundle already lets the store deliver one ABI per phone; an APK built for sideloading is
 * split per ABI instead (the two settings cannot be combined), so each phone installs only its own
 * native libraries.
 */
val buildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }

android {
    namespace = "app.sachnoi"

    defaultConfig {
        applicationId = "app.sachnoi"
        versionCode = 1
        versionName = "0.0.1"

        if (buildingBundle) ndk { abiFilters += phoneAbis }
    }

    // NewPipeExtractor (background music) uses java.nio.file and newer java.time below API 33.
    compileOptions { isCoreLibraryDesugaringEnabled = true }

    splits {
        abi {
            isEnable = !buildingBundle
            reset()
            include(*phoneAbis.toTypedArray())
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal app, sideloaded: the debug key lets the release install over the current
            // build without losing the library, history and voices. Use a real key to publish.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs {
            // sherpa-onnx's C and C++ APIs: the app uses its JNI library, which needs only onnxruntime.
            excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
        }
        resources {
            excludes +=
                listOf(
                    // BouncyCastle's post-quantum parameter tables (pdfbox only needs classic PDF crypto).
                    "org/bouncycastle/pqc/**",
                    // kotlinx-coroutines debug agent data, unused in the app.
                    "DebugProbesKt.bin",
                )
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:data"))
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
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)

    androidTestImplementation(project(":feature:reader"))
    androidTestImplementation(project(":text:normalizer-vi"))
    androidTestImplementation(project(":parser:api"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.core)
}
