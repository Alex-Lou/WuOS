import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// CI passes the run number (-PbuildNumber=N): it is the versionCode, and the
// app compares it with the latest release to offer updates. Local builds: 1,
// and they never look for updates (FROM_CI false).
val ciBuildNumber = (findProperty("buildNumber") as String?)?.toIntOrNull()
val buildNumber = ciBuildNumber ?: 1

// The version people see (version.properties): MAJOR.MINOR, and PATCH = builds since this MINOR began.
val release = Properties().apply { rootProject.file("version.properties").reader().use { load(it) } }
val shownVersion = if (ciBuildNumber == null) "${release["major"]}.${release["minor"]}.0-local"
    else "${release["major"]}.${release["minor"]}.${maxOf(0, buildNumber - (release["since"] as String).toInt())}"

android {
    namespace = "app.wuos"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.wuos"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = shownVersion
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
        buildConfigField("boolean", "FROM_CI", (ciBuildNumber != null).toString())
    }

    // Release signing comes from the environment (GitHub secrets in CI).
    // Always the same key, so each new APK installs over the previous one.
    val keystorePath = System.getenv("WUOS_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("WUOS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WUOS_KEY_ALIAS")
                keyPassword = System.getenv("WUOS_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    // Robolectric: the windows over other apps (the Claude bubble) really built and touched in the tests.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    // The Claude bubble shows itself as Chrome (its user agent hints), so claude.ai does not stop it as an app's web view.
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // The MemoCat security console: HTTPS calls and its live link (STOMP over WebSocket).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // « Appareil photo »: CameraX (AndroidX only, no Google Play services). 1.5.x is the newest line
    // that still builds with compileSdk 35 and AGP 8.7 (1.6 asks for compileSdk 36 and AGP 8.9).
    val cameraX = "1.5.3"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-video:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    // The phone's own modes (Nuit, Portrait, HDR, Beauté), only where its maker offers them to CameraX.
    implementation("androidx.camera:camera-extensions:$cameraX")
    // Its scanner: QR codes and barcodes read on the phone (pure Java, no network, no Play services).
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
