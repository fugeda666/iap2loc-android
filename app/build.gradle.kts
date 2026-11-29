import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseSigningProperties = Properties().apply {
    val file = rootProject.file(".release-signing/signing.properties")
    if (file.isFile) file.inputStream().use(::load)
}
val releaseKeyStore = rootProject.file(".release-signing/iap2loc-release.jks")
val hasReleaseSigning = releaseKeyStore.isFile && listOf("storePassword", "keyAlias", "keyPassword")
    .all { !releaseSigningProperties.getProperty(it).isNullOrBlank() }

gradle.taskGraph.whenReady {
    if (allTasks.any { it.name.contains("Release", ignoreCase = true) } && !hasReleaseSigning) {
        throw GradleException("Release builds require .release-signing/iap2loc-release.jks and signing.properties")
    }
}

android {
    namespace = "com.fua.iap2loc"
    compileSdk = 35
    layout.buildDirectory.set(rootProject.layout.projectDirectory.dir(".android-build/app"))

    defaultConfig {
        applicationId = "com.fua.iap2loc"
        minSdk = 29
        targetSdk = 35
        versionCode = 106
        versionName = "1.0.6"
        ndk { abiFilters += "arm64-v8a" }
    }

    flavorDimensions += "edition"
    productFlavors {
        create("bundle") {
            dimension = "edition"
            resValue("string", "map_asset_path", "index.html")
        }
        create("standard") {
            dimension = "edition"
            resValue("string", "map_asset_path", "index.html")
        }
    }

    sourceSets {
        getByName("main") { assets.setSrcDirs(emptyList<String>()) }
        getByName("bundle") { assets.setSrcDirs(listOf("src/main/assets/map", "src/main/assets/identity")) }
        getByName("standard") { assets.setSrcDirs(listOf("src/main/assets/map")) }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseKeyStore
                storePassword = releaseSigningProperties.getProperty("storePassword")
                keyAlias = releaseSigningProperties.getProperty("keyAlias")
                keyPassword = releaseSigningProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-debug.pro", "proguard-rules.pro")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation(files("libs/liquidglass-v2.0.11.aar"))
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
