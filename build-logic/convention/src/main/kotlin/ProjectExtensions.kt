import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

internal object SachNoiConfig {
    const val COMPILE_SDK = 37

    // Compose 1.13+ requires API 37.1 or later.
    const val COMPILE_SDK_MINOR = 2
    const val TARGET_SDK = 36
    const val MIN_SDK = 26
    const val BASE_NAMESPACE = "app.sachnoi"
}

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

/** `:feature:library` -> `app.sachnoi.feature.library`, `:parser:txt-docx-fb2` -> `app.sachnoi.parser.txtdocxfb2`. */
internal val Project.defaultNamespace: String
    get() = SachNoiConfig.BASE_NAMESPACE + path.replace(':', '.').replace("-", "")

internal fun Project.configureKotlinJvmTarget() {
    tasks.withType(KotlinJvmCompile::class.java).configureEach {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
}

internal fun Project.configureKtlint() {
    pluginManager.apply("org.jlleitschuh.gradle.ktlint")
}
