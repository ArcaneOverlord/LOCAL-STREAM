import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Enable only if present in your offline CoGo / AndroidIDE repo:
    // alias(libs.plugins.kotlin.serialization)
    // alias(libs.plugins.ksp)
}

val keystorePropsFile = rootProject.file("release.properties")
val keystoreProps = Properties()

val hasValidSigningProps = keystorePropsFile.exists().also { exists ->
    if (exists) {
        FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
    }
}.let { exists ->
    exists && listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { key ->
        !keystoreProps.getProperty(key).isNullOrBlank()
    }
}

android {
    namespace = "com.arcane.localstream"
    compileSdk = 36

    lint {
        checkReleaseBuilds = false
        // Work around an upstream Compose lint detector NPE with the current AGP/Kotlin toolchain.
        // Keep every other lint check enabled; re-enable after the detector is fixed upstream.
        disable += "MutableCollectionMutableState"
    }

    signingConfigs {
        if (hasValidSigningProps) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    defaultConfig {
        applicationId = "com.arcane.localstream"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["listener"] = "com.arcane.localstream.testreport.JUnitXmlRunListener"
        testInstrumentationRunnerArguments["newRunListenerMode"] = "true"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            if (hasValidSigningProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,INDEX.LIST,io.netty.versions.properties}"
            excludes += "META-INF/kotlinx_coroutines_core.version"

            pickFirsts += listOf(
                "nonJvmMain/default/linkdata/package_androidx/0_androidx.knm",
                "nonJvmMain/default/linkdata/root_package/0_.knm",
                "nonJvmMain/default/linkdata/module",
                "nativeMain/default/linkdata/root_package/0_.knm",
                "nativeMain/default/linkdata/module",
                "commonMain/default/linkdata/root_package/0_.knm",
                "commonMain/default/linkdata/module",
                "commonMain/default/linkdata/package_androidx/0_androidx.knm",
                "META-INF/kotlin-project-structure-metadata.json"
            )
            merges += listOf(
                "commonMain/default/manifest",
                "nonJvmMain/default/manifest",
                "nativeMain/default/manifest"
            )
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:deprecation")
}

val ktorVersion = "3.0.3"
val roomVersion = "2.7.0"

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.collection.ktx)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Local device instrumentation; no Firebase, screenshot, or cloud reporting dependency.
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(libs.androidx.junit)
    testImplementation("junit:junit:4.13.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    implementation("io.ktor:ktor-server-core-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-cio-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-partial-content-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-auto-head-response-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-status-pages-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-cors-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:$ktorVersion")

    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    // ksp("androidx.room:room-compiler:$roomVersion")

    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.google.zxing:core:3.5.3")
}
