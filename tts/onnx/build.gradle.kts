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
        sha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"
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
    implementation(project(":core:common"))
    implementation(files(extractSherpaOnnx.flatMap { it.classesJar }))
}
