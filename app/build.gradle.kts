plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.meridian.client"
    // Compose 1.13 and Coil 3.7 need the 37.1 minor SDK to compile against.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.meridian.client"
        minSdk = 26
        targetSdk = 37
        // Given by the workflow. The app looks for updates by the code, and not at all when it is 1.
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "dev"
    }

    // What users install. Compose is several times slower in a debuggable build, so only this one says
    // anything about smoothness. Signed with the debug key, as every build so far: Android updates an
    // app only with a package signed by the same key.
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // One APK per ABI plus a universal one: phones, tablets and TVs ship as arm64-v8a or
    // armeabi-v7a (many TVs run a 32-bit system on a 64-bit CPU).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    // libmpv, once `mise run libmpv` has built it; without it the app has ExoPlayer only.
    sourceSets.named("main") {
        jniLibs.directories.add("${System.getenv("MERIDIAN_CLIENT_CACHE") ?: "${System.getProperty("user.home")}/.cache/meridian-client"}/libmpv/jniLibs")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core:api"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.mochi.compose)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.androidx.palette)
    implementation(libs.coil.network.ktor3)
    implementation(libs.coil.network.cache.control)
    implementation(libs.coil.gif)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
