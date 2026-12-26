import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // JVM screenshot tests of the real Compose UI (no emulator): ./gradlew recordPaparazziDebug
    id("app.cash.paparazzi")
}

// Release signing is read from keystore.properties (never committed).
// Keys: storeFile, storePassword, keyAlias, keyPassword
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    // The touch tests need the merged resources and manifest.
    testOptions { unitTests.isIncludeAndroidResources = true }
    namespace = "dev.cascade.launcher"
    compileSdk = 35

    defaultConfig {
        // Never change this or the signing key again: Android would treat the next version as another app.
        applicationId = "dev.cascade.launcher"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "5.2.0"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Play Protect can refuse APKs opened from a browser or file manager that ask for notification
    // access. -PwithoutNotificationFilter builds a release without that service; the app notices
    // and hides everything that belongs to it.
    if (project.hasProperty("withoutNotificationFilter")) {
        sourceSets.getByName("release").manifest.srcFile("src/withoutFilter/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    dependenciesInfo {
        // Don't embed the dependency metadata block in the APK.
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Recomposition check: `./gradlew :app:compileDebugKotlin -PcomposeReports` writes the Compose
// compiler's stability/skippability reports to app/build/compose-reports (off in normal builds).
if (project.hasProperty("composeReports")) {
    composeCompiler {
        reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
        metricsDestination.set(layout.buildDirectory.dir("compose-reports"))
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.datastore:datastore:1.1.7")
    // Installs the bundled baseline profiles (Compose + ours) for sideloaded APKs, so the UI
    // is ahead-of-time compiled instead of running interpreted/JIT on the first launches.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // Touch tests: real finger movements on the real screens, without a phone.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Screenshot tests and touch tests each bring their own Android runtime, and only one fits into
// a process: every test class gets a fresh one.
tasks.withType<Test>().configureEach {
    forkEvery = 1
    maxParallelForks = 2
}
