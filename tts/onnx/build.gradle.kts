plugins {
    alias(libs.plugins.sachnoi.android.library)
}

// sherpa-onnx is only published as an AAR on GitHub Releases: download, verify, extract.
val sherpaOnnxVersion =
    libs.versions.sherpa.onnx
        .get()
val extractSherpaOnnx =
    tasks.register<ExtractAarTask>("extractSherpaOnnx") {
        url =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar"
        sha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
        cacheFile = File(gradle.gradleUserHomeDir, "caches/sachnoi/sherpa-onnx-$sherpaOnnxVersion.aar")
        classesJar = layout.buildDirectory.file("sherpa-onnx/classes.jar")
        jniDir = layout.buildDirectory.dir("sherpa-onnx/jni")
    }

android {
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(extractSherpaOnnx, ExtractAarTask::jniDir)
    }
}

dependencies {
    api(project(":tts:api"))
    implementation(project(":text:phonemizer-vi"))
    implementation(project(":core:common"))
    implementation(files(extractSherpaOnnx.flatMap { it.classesJar }))
}
