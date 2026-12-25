pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirrors reduce dependency on a single
        // endpoint when Maven Central rate-limits hosted CI runners (HTTP 429).
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        maven { url = uri("https://maven-central-asia.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // CI/local prep script installs the exact upstream ORT 1.27.1 AAR here.
        maven { url = uri("$rootDir/.ci/maven") }
        google()
        // Primary + APAC fallback mirrors, followed by canonical Maven Central.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        maven { url = uri("https://maven-central-asia.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        // Official sherpa-onnx Android artifacts are published through JitPack.
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "DEADSHOT-AI"
include(":app")
