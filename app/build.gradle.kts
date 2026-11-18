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

android {
    namespace = "dev.grubfx.pbs.android.client"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.grubfx.pbs.android.client"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "PBS_REPOSITORY", envBuildConfigStr("PBS_REPOSITORY"))
        buildConfigField("String", "PBS_NAMESPACE", envBuildConfigStr("PBS_NAMESPACE"))
        buildConfigField("String", "PBS_BACKUP_ID", envBuildConfigStr("PBS_BACKUP_ID", "android-device"))
        buildConfigField("String", "PBS_SECRET_TOKEN", envBuildConfigStr("PBS_SECRET_TOKEN"))
        buildConfigField("String", "PBS_FINGERPRINT", envBuildConfigStr("PBS_FINGERPRINT"))
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.security.crypto)

    debugImplementation(libs.androidx.ui.tooling)
}
