plugins {
    alias(libs.plugins.liora.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

// Sync with the user's own Liora server (server/): what they say to each other, and the phone's side of it.
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.data)
            implementation(projects.core.common)
            implementation(libs.ktor.client.core)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        jvmTest.dependencies {
            implementation(libs.ktor.client.mock)
        }
    }
}
