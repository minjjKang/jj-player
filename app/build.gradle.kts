import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    kotlin("plugin.serialization")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val enableExoPlayerExperiment = providers.gradleProperty("exoPlayerExperiment").orNull == "true"
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

val vlcModule = "org.videolan.android:libvlc-all:3.7.8"
val vlcAar = configurations.detachedConfiguration(dependencies.create("$vlcModule@aar"))
// Prefab's required shared STL also contributes an NDK runtime ahead of dependency AARs.
// Give the playback engine's own runtime app-source priority during the JNI merge.
val extractVlcRuntime by tasks.registering(Sync::class) {
    from(vlcAar.elements.map { zipTree(it.single().asFile) })
    include("jni/*/libc++_shared.so")
    into(layout.buildDirectory.dir("generated/vlcRuntime"))
}

tasks.named("preBuild") { dependsOn(extractVlcRuntime) }

android {
    sourceSets["main"].jniLibs.srcDir(extractVlcRuntime.map { it.destinationDir.resolve("jni") })
    namespace = "dev.jj.player"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    defaultConfig {
        externalNativeBuild {
            cmake { arguments += "-DANDROID_STL=c++_shared" }
        }
        buildConfigField("boolean", "EXOPLAYER_EXPERIMENT", "false")
        manifestPlaceholders["appLabel"] = "@string/app_name"
        applicationId = "dev.jj.player"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "1.0.0"
    }

    val storeFilePath = keystoreProperties.getProperty("storeFile")?.trim()
    val storePasswordValue = keystoreProperties.getProperty("storePassword")?.trim()
    val keyAliasValue = keystoreProperties.getProperty("keyAlias")?.trim()
    val keyPasswordValue = keystoreProperties.getProperty("keyPassword")?.trim()
    if (!storeFilePath.isNullOrEmpty() &&
        !storePasswordValue.isNullOrEmpty() &&
        !keyAliasValue.isNullOrEmpty() &&
        !keyPasswordValue.isNullOrEmpty()
    ) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(storeFilePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildFeatures {
        prefab = true
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (enableExoPlayerExperiment) {
                applicationIdSuffix = ".exoexperiment"
                buildConfigField("boolean", "EXOPLAYER_EXPERIMENT", "true")
                manifestPlaceholders["appLabel"] = "@string/exo_experiment_app_name"
            }
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
        }
    }

    packaging {
        jniLibs { pickFirsts += "lib/*/libc++_shared.so" }
        dex { useLegacyPackaging = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(vlcModule)
    implementation("io.github.peerless2012:ass:0.5.1")
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-inspector-frame:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")

    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.startup:startup-runtime:1.1.1")
    implementation("androidx.emoji2:emoji2:1.4.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("androidx.datastore:datastore-preferences:1.1.7")

    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.room:room-testing:2.8.4")
}
