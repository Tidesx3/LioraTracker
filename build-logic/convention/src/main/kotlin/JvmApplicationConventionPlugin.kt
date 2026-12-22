import app.liora.buildlogic.LioraConfig
import app.liora.buildlogic.configureQuality
import app.liora.buildlogic.lib
import app.liora.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** A program for the JVM, in plain Kotlin: the server at home. */
class JvmApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        pluginManager.apply("application")
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = LioraConfig.javaVersion
            targetCompatibility = LioraConfig.javaVersion
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions { jvmTarget.set(LioraConfig.jvmTarget) }
        }
        dependencies {
            "implementation"(platform(libs.lib("koin-bom")))
            "implementation"(libs.lib("koin-core"))
            "implementation"(libs.lib("kotlinx-coroutines-core"))
            "testImplementation"("org.jetbrains.kotlin:kotlin-test")
            "testImplementation"(libs.lib("kotlinx-coroutines-test"))
        }
        configureQuality()
    }
}
