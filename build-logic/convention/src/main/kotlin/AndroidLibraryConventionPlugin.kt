import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.library")
            configureKtlint()
            extensions.configure<LibraryExtension> {
                namespace = defaultNamespace
                compileSdk {
                    version = release(SachNoiConfig.COMPILE_SDK) { minorApiLevel = SachNoiConfig.COMPILE_SDK_MINOR }
                }
                defaultConfig {
                    minSdk = SachNoiConfig.MIN_SDK
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }
            configureKotlinJvmTarget()
            dependencies {
                add("testImplementation", libs.findLibrary("junit").get())
            }
        }
    }
}
