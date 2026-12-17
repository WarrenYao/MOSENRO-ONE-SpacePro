import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

// Prepared explicitly by tools/astra/prepare_speech.py. A clean offline checkout
// retains system speech without trying to resolve optional native libraries.
val speechCache = rootProject.file(".gradle/astra-speech")
// Model inclusion is an explicit build choice. A local cache alone must not affect output.
val embeddedSpeech = providers.gradleProperty("mosenroOfflineSpeech").orNull?.toBooleanStrict() ?: false
val verifySpeech by tasks.registering {
    val root = speechCache.resolve("assets")
    val manifest = rootProject.file("tools/astra2/speech.sha256")
    inputs.files(root, manifest)
    doLast {
        val expected = manifest.readLines().associate { it.substringAfter("  ") to it.substringBefore("  ") }
        val actual = root.walkTopDown().filter { it.isFile }.associate { file ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val chunk = ByteArray(65536)
                while (true) {
                    val count = stream.read(chunk)
                    if (count < 0) break
                    digest.update(chunk, 0, count)
                }
            }
            file.relativeTo(root).invariantSeparatorsPath to digest.digest().joinToString("") { "%02x".format(it) }
        }
        check(actual == expected) { "离线模型缓存不完整或指纹不符，请先运行 python3 tools/astra/prepare_speech.py" }
    }
}
if (embeddedSpeech) tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifySpeech) }

android {
    namespace = "com.mosenro.one.lab"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mosenro.one.lab"
        minSdk = 35
        targetSdk = 35
        versionCode = 55
        versionName = "0.11.0-rc34"
        buildConfigField("boolean", "ASTRA_LAB", "false")
        buildConfigField("boolean", "WEB_FIXTURE_INSPECTION", "false")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        debug {
            // Use a separate package to test first launch without touching saved workspaces.
            val isolated = providers.gradleProperty("mosenroIsolatedInstall").orNull
            if (isolated != null && isolated != "false") {
                val suffix = if (isolated == "true") "fresh" else isolated
                require(Regex("[a-z][a-z0-9]*").matches(suffix))
                applicationIdSuffix = ".$suffix"
            }
            providers.gradleProperty("mosenroFixtureResources").orNull?.let { fixture ->
                require(isolated in setOf("p02qa", "p03qa", "astra2qa")) { "Fixture trust requires an isolated QA package" }
                sourceSets.getByName("debug").res.srcDir(fixture)
                buildConfigField("boolean", "ASTRA_LAB", (isolated == "astra2qa").toString())
                buildConfigField("boolean", "WEB_FIXTURE_INSPECTION", (isolated == "p03qa").toString())
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("main").apply {
        java.srcDir(if (embeddedSpeech) "src/vosk/java" else "src/systemOnly/java")
        if (embeddedSpeech) assets.srcDir(speechCache.resolve("assets"))
    }
    if (embeddedSpeech) {
        sourceSets.getByName("androidTest").apply {
            java.srcDir("src/voskTest/java")
            assets.srcDir(speechCache.resolve("test-assets"))
        }
    }
}

dependencies {
    if (embeddedSpeech) {
        implementation("net.java.dev.jna:jna:5.18.1@aar")
        implementation("com.alphacephei:vosk-android:0.3.75@aar")
    }
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
    implementation(libs.androidx.core.ktx)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
