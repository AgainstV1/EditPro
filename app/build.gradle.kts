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
        // CI passes -PversionCode=<run number> so each build installs over the last one.
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One fixed key for every build, so an APK installs straight over the previous one.
    // Generated once and committed; the app is personal and the repo is public.
    signingConfigs {
        create("editpro") {
            storeFile = rootProject.file("signing/editpro-release.p12")
            storePassword = "editpro-release-key"
            keyAlias = "editpro"
            keyPassword = "editpro-release-key"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("editpro")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Non-debuggable build for real-world use: Compose is far slower in debug builds.
    buildTypes {
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("editpro")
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
    buildFeatures { compose = true }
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

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
