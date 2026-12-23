import java.util.Properties

plugins {
    alias(libs.plugins.liora.jvm.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// The user's own Liora server: phones sync with it, and it keeps backups. It runs on the same data layer as the
// app, in one process and one folder (docs/server.md).
val lioraVersion =
    providers
        .fileContents(rootProject.layout.projectDirectory.file("version.properties"))
        .asText
        .map { text -> Properties().apply { load(text.reader()) }.getProperty("version") }

application {
    mainClass = "app.liora.server.MainKt"
    applicationName = "liora-server"
}

room {
    schemaDirectory("$projectDir/schemas")
}

// The web app, as :web builds it with Node.
val webApp = configurations.dependencyScope("webApp")
val webAppFiles = configurations.resolvable("webAppFiles") { extendsFrom(webApp.get()) }

tasks.processResources {
    from(webAppFiles) { into("app") }
    // The exercise catalog the app ships, and its typeface.
    from(rootProject.layout.projectDirectory.file("app/android/src/main/assets/seed/exercises.json")) { into("seed") }
    from(rootProject.layout.projectDirectory.file("core/designsystem/src/commonMain/composeResources/font/sora.ttf")) {
        into("web")
    }
    from(
        rootProject.layout.projectDirectory.file("app/android/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png"),
    ) {
        into("web")
        rename { "logo.png" }
    }
    val version = lioraVersion
    inputs.property("version", version)
    filesMatching("version.txt") { expand("version" to version.get()) }
}

tasks.register<JavaExec>("preview") {
    description = "Runs a server with made-up training on this computer, to look at the web app (Preview.kt)."
    mainClass = "app.liora.server.PreviewKt"
    classpath = sourceSets.test.get().runtimeClasspath
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
    implementation(projects.core.domain)
    implementation(projects.core.database)
    implementation(projects.core.data)
    implementation(projects.sync.server)

    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.server.html.builder)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.mcp.kotlin.server)
    implementation(libs.bouncycastle)
    implementation(libs.zxing.core)
    runtimeOnly(libs.logback.classic)
    ksp(libs.room.compiler)
    webApp(project(path = projects.web.path, configuration = "site"))

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.room.testing)
}
