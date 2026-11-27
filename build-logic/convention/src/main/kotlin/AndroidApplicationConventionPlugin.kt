import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            configureKtlint()
            extensions.configure<ApplicationExtension> {
                compileSdk {
                    version = release(SachNoiConfig.COMPILE_SDK) { minorApiLevel = SachNoiConfig.COMPILE_SDK_MINOR }
                }
                defaultConfig {
                    minSdk = SachNoiConfig.MIN_SDK
                    targetSdk = SachNoiConfig.TARGET_SDK
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }
            configureKotlinJvmTarget()
        }
    }
}
