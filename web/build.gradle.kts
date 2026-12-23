plugins {
    base
}

// The web app (README), which the server carries. It's TypeScript, built with Node; here is only what lets Gradle do
// that when it's needed.
val npm = if (providers.systemProperty("os.name").get().startsWith("Windows")) "npm.cmd" else "npm"

val packages =
    tasks.register<Exec>("packages") {
        description = "Fetches the packages the web app is built with."
        inputs.files("package.json", "package-lock.json")
        outputs.file("node_modules/.package-lock.json")
        commandLine(npm, "ci", "--no-audit", "--no-fund")
    }

/** Everything the web app is made of. The typeface and the logo are the app's own files. */
val sources =
    files(
        fileTree("src"),
        fileTree("test"),
        "index.html",
        "package.json",
        "package-lock.json",
        "tsconfig.json",
        "vite.config.ts",
        ".prettierrc.json",
        ".prettierignore",
        rootProject.file("core/designsystem/src/commonMain/composeResources/font/sora.ttf"),
        rootProject.file("app/android/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png"),
    )

val site =
    tasks.register<Exec>("site") {
        description = "Builds the web app."
        dependsOn(packages)
        inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.dir(layout.buildDirectory.dir("site"))
        commandLine(npm, "run", "build")
    }

val checkSources =
    tasks.register<Exec>("checkSources") {
        description = "Checks the web app's types, formatting and tests."
        dependsOn(packages)
        inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.upToDateWhen { true }
        commandLine(npm, "run", "check")
    }

tasks.assemble { dependsOn(site) }
tasks.check { dependsOn(checkSources) }

configurations.consumable("site")
artifacts.add("site", layout.buildDirectory.dir("site")) { builtBy(site) }
