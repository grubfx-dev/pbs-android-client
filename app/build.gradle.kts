plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val envMap = mutableMapOf<String, String>()
val envContent = providers.fileContents(rootProject.layout.projectDirectory.file(".env")).asText.orNull
if (envContent != null) {
    envContent.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isNotEmpty() && !line.startsWith("#") && line.contains("=")) {
            val key = line.substringBefore("=").trim()
            val value = line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'")
            envMap[key] = value
        }
    }
}

fun envBuildConfigStr(key: String, default: String = ""): String {
    val escaped = (envMap[key] ?: default)
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
    return "\"$escaped\""
}

val gitVersionProvider = providers.exec {
    commandLine("git", "describe", "--tags", "--always")
}.standardOutput.asText.map { raw ->
    raw.trim().removePrefix("v")
}

val semanticVersion: String =
    providers.environmentVariable("PBS_VERSION")
        .orElse(gitVersionProvider)
        .orElse(providers.gradleProperty("appVersion"))
        .orElse("0.1.0")
        .get()

/**
 * True when a release keystore is available.
 *
 * Without a keystore (e.g. a fork without the release secrets) the release build falls back
 * to the debug key so that CI still produces an installable APK instead of failing.
 */
val releaseKeystoreConfigured: Boolean =
    providers.environmentVariable("PBS_KEYSTORE_PATH")
        .orElse(providers.gradleProperty("release.storeFile"))
        .map { file(it).exists() }
        .getOrElse(false)

/**
 * Turns the semantic version into the numeric version code Android uses:
 * major * 10_000 + minor * 100 + patch (e.g. 0.2.0 -> 200).
 */
fun versionCodeOf(version: String): Int {
    val semver = Regex("""\d+\.\d+\.\d+""").find(version)?.value ?: return 1
    val parts = semver.split('.').map { it.toIntOrNull() ?: 0 }

    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return (major * 10_000 + minor * 100 + patch).coerceAtLeast(1)
}

android {
    namespace = "dev.grubfx.pbs.android.client"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.grubfx.pbs.android.client"
        minSdk = 33
        targetSdk = 37
        versionCode = versionCodeOf(semanticVersion)
        versionName = semanticVersion

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "PBS_REPOSITORY", envBuildConfigStr("PBS_REPOSITORY"))
        buildConfigField("String", "PBS_NAMESPACE", envBuildConfigStr("PBS_NAMESPACE"))
        buildConfigField("String", "PBS_BACKUP_ID", envBuildConfigStr("PBS_BACKUP_ID", "android-device"))
        buildConfigField("String", "PBS_SECRET_TOKEN", envBuildConfigStr("PBS_SECRET_TOKEN"))
        buildConfigField("String", "PBS_FINGERPRINT", envBuildConfigStr("PBS_FINGERPRINT"))
    }

    signingConfigs {
        create("release") {
            val storePath = providers.environmentVariable("PBS_KEYSTORE_PATH")
                .orElse(providers.gradleProperty("release.storeFile"))
                .orNull
            if (!storePath.isNullOrBlank() && file(storePath).exists()) {
                storeFile = file(storePath)
                storePassword = providers.environmentVariable("PBS_KEYSTORE_PASSWORD")
                    .orElse(providers.gradleProperty("release.storePassword"))
                    .orNull
                keyAlias = providers.environmentVariable("PBS_KEY_ALIAS")
                    .orElse(providers.gradleProperty("release.keyAlias"))
                    .orNull
                keyPassword = providers.environmentVariable("PBS_KEY_PASSWORD")
                    .orElse(providers.gradleProperty("release.keyPassword"))
                    .orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (releaseKeystoreConfigured) {
                signingConfigs.getByName("release")
            } else {
                // No keystore configured (e.g. a fork without the release secrets).
                // Fall back to the debug key so the CI pipeline still produces an APK.
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
    compileSdkMinor = 2
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.work.runtime.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.ui.tooling)
}
