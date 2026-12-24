plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
val ciVersionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull() ?: 633
val ciVersionName = providers.environmentVariable("DEADSHOT_VERSION_NAME").orNull ?: "1.0.1"

android {
    namespace = "com.deadshot.ai"
    compileSdk = 36
    ndkVersion = "29.0.13113456"
    buildTypes {
        getByName("debug") {
            // Each hosted runner creates a fresh debug certificate. Use a repair
            // package ID so this APK can be installed beside the owner's existing app
            // without forcing an uninstall or destroying its encrypted local data.
            applicationIdSuffix = ".repair"
            versionNameSuffix = "-repair"
            manifestPlaceholders["deadshotAppLabel"] = "DEADSHOT AI Repair"
        }
        getByName("release") {
            manifestPlaceholders["deadshotAppLabel"] = "DEADSHOT AI"
        }
    }
    defaultConfig {
        manifestPlaceholders["deadshotAppLabel"] = "DEADSHOT AI"
        applicationId = "com.deadshot.ai"
        minSdk = 30
        targetSdk = 36
        versionCode = ciVersionCode
        versionName = ciVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_PLATFORM=android-30", "-DGGML_NATIVE=OFF",
                    "-DGGML_OPENMP=OFF", "-DGGML_LLAMAFILE=OFF", "-DLLAMA_OPENSSL=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF", "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF", "-DLLAMA_BUILD_COMMON=ON")
            }
        }
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    androidResources {
        // .gzasset avoids AAPT's terminal .gz rewriting while retaining the upstream gzip bytes.
        noCompress += listOf("gguf", "gzasset", "tflite")
    }
    packaging {
        // llama.cpp loads GGML CPU backends as dynamic plugins by scanning
        // ApplicationInfo.nativeLibraryDir. Modern APK packaging otherwise
        // leaves these .so files unextracted inside the APK ZIP, so the native
        // directory scan finds zero backends on Android 11+.
        jniLibs { useLegacyPackaging = true }
        resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "sherpa-onnx/native/**", "**/sherpa-onnx/native/**") }
    }
}
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}


// Generated evidence for Engine Forge: real resolved Android runtime Maven coordinates.
// SourceSet.assets receives a concrete File to remain compatible with current AGP versions.
val engineForgeAssetRoot = layout.buildDirectory.dir("generated/deadshot-assets").get().asFile
val engineForgeInventoryFile = java.io.File(engineForgeAssetRoot, "engine-forge/maven-dependencies.json")
val generateEngineForgeDependencyInventory = tasks.register("generateEngineForgeDependencyInventory") {
    outputs.file(engineForgeInventoryFile)
    doLast {
        val runtimeConfigurations = listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")
        val coordinates = runtimeConfigurations.flatMap { configurationName ->
            configurations.getByName(configurationName).incoming.resolutionResult.allComponents.mapNotNull { component ->
                val module = component.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier
                    ?: return@mapNotNull null
                Triple(module.group, module.module, module.version)
            }
        }.distinct().sortedWith(compareBy<Triple<String, String, String>>({ it.first }, { it.second }, { it.third }))
        require(coordinates.isNotEmpty()) {
            "Engine Forge cannot package an empty resolved Android runtime dependency inventory."
        }
        require(coordinates.size <= 500) {
            "Resolved Android runtime dependency inventory exceeds Engine Forge's 500-item safety limit."
        }
        val dependenciesJson = coordinates.joinToString(",\\n") { (group, artifact, version) ->
            """    {"group":"$group","artifact":"$artifact","version":"$version"}"""
        }
        val inventory = """{
  "schemaVersion": 1,
  "source": "Gradle resolved Android runtime dependency graph",
  "configuration": "debugRuntimeClasspath+releaseRuntimeClasspath",
  "dependencyCount": ${coordinates.size},
  "dependencies": [
$dependenciesJson
  ]
}
"""
        engineForgeInventoryFile.parentFile.mkdirs()
        engineForgeInventoryFile.writeText(inventory, Charsets.UTF_8)
    }
}
android.sourceSets.getByName("main").assets.srcDir(engineForgeAssetRoot)
tasks.named("preBuild").configure {
    dependsOn(generateEngineForgeDependencyInventory)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.google.android.gms:play-services-litert:17.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    // Subject segmentation is loaded on demand through Google Play services (no startup model load).
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("org.commonmark:commonmark:0.24.0")
    // Local-only Bengali/English OCR for the explicitly owner-consented one-shot screen flow.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("com.github.k2-fsa:sherpa-onnx:1.13.5") {
        exclude(group = "com.github.k2-fsa.sherpa-onnx", module = "sherpa-onnx-jvm")
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
