plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.editpro"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.editpro"
        minSdk = 26
        targetSdk = 34
        val releaseTag = (project.findProperty("releaseTag") as String?)?.trim().orEmpty()
        val ciRunNumber = (project.findProperty("versionCode") as String?)?.toIntOrNull()
        val baseVersionName = "0.3.0"
        val resolvedVersionName = releaseTag.removePrefix("v").ifBlank { baseVersionName }
        val versionDisplay = when {
            releaseTag.isNotBlank() -> releaseTag
            ciRunNumber != null -> "v$baseVersionName · run #$ciRunNumber"
            else -> "v$baseVersionName · dev"
        }
        // CI passes -PversionCode=<run number> so each build installs over the last one.
        versionCode = ciRunNumber ?: 1
        versionName = resolvedVersionName
        buildConfigField("String", "VERSION_DISPLAY", "\"$versionDisplay\"")
        // whisper-android only ships arm64-v8a; dropping other ABIs avoids duplicate ML runtimes.
        ndk {
            abiFilters += "arm64-v8a"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The signing key comes from the CI secrets (KEYSTORE_PATH / KEYSTORE_PASSWORD / KEY_ALIAS /
    // KEY_PASSWORD). The workflow decodes KEYSTORE_BASE64 into a file and points KEYSTORE_PATH at
    // it. Without those variables the release build is simply unsigned - a local debug build does
    // not need them.
    val keystorePath: String? = System.getenv("KEYSTORE_PATH")?.takeIf { file(it).length() > 0 }
    signingConfigs {
        if (keystorePath != null) {
            create("editpro") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("editpro")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Non-debuggable build for real-world use: Compose is far slower in debug builds.
    buildTypes {
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.findByName("editpro")
            applicationIdSuffix = ".fast"
            matchingFallbacks += "release"
        }
    }

    applicationVariants.all {
        val variantName = name
        outputs.all {
            val out = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            out?.outputFileName = if (variantName == "debug") "EditPro.apk" else "EditPro-$variantName.apk"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // On-device AI runtimes (no Termux / external server required)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
    implementation("com.google.mediapipe:tasks-vision:0.10.18")
    implementation("dev.ffmpegkit-maintained:whisper-android:1.0.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
