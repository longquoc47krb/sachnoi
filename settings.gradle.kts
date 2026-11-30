pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Only on JitPack: Tesseract4Android (Apache-2.0) and NewPipeExtractor (GPL-3.0, background
        // music from YouTube). Nothing else comes from there.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter {
                includeGroup("cz.adaptech.tesseract4android")
                includeGroupByRegex("(?i)com\\.github\\.teamnewpipe.*")
            }
        }
    }
}

rootProject.name = "SachNoi"

include(":app")

include(":core:model")
include(":core:common")
include(":core:database")
include(":core:designsystem")
include(":core:data")

include(":feature:library")
include(":feature:reader")
include(":feature:player")
include(":feature:settings")
include(":feature:voices")

include(":parser:api")
include(":parser:epub")
include(":parser:pdf")
include(":parser:mobi")
include(":parser:txt-docx-fb2")

include(":audio:cache")
include(":ocr")
include(":tts:api")
include(":tts:system")
include(":tts:onnx")

include(":text:normalizer-vi")
include(":text:phonemizer-vi")
include(":text:english-vi")
