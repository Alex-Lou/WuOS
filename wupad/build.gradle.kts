plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// WuPad: WuOS's keyboard on its own, for a phone without WuOS. Not a copy: the
// keyboard's files are taken from app/ at each build (shareKeyboard below), so
// every change to WuOS's keyboard is in WuPad too. Its own screens: src/ (app.wupad).
val ciBuildNumber = (findProperty("buildNumber") as String?)?.toIntOrNull()
val buildNumber = ciBuildNumber ?: 1

val shared = layout.buildDirectory.dir("shared")

val shareKeyboard by tasks.registering(Sync::class) {
    from("../app/src/main/java") {
        include(
            "app/wuos/keyboard/**",
            "app/wuos/ui/Theme.kt",
            "app/wuos/ui/WuIcons.kt",
            "app/wuos/ui/KeyboardBits.kt",
            "app/wuos/ui/TextMenu.kt",
            "app/wuos/system/Device.kt",
            "app/wuos/system/CrashJournal.kt",
            "app/wuos/home/Prefs.kt",
            "app/wuos/home/JsonStore.kt",
            // Our server's channel files (which build to take): the same reading as WuOS's « Tour de contrôle ».
            "app/wuos/update/Channel.kt",
            // The emergency control (docs/controle-urgence.md): off until this phone joins the Tower.
            "app/wuos/control/**",
            "app/wuos/ui/JoinTower.kt",
        )
        into("java")
    }
    from("../app/src/main/assets") {
        include("fr_words.txt", "fr_forms.txt", "kaomoji.json")
        into("assets")
    }
    into(shared)
}

android {
    // The same namespace as WuOS: the keyboard's files read app.wuos.R (its fonts, its layouts).
    namespace = "app.wuos"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.wupad"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
        buildConfigField("boolean", "FROM_CI", (ciBuildNumber != null).toString())
    }

    sourceSets["main"].apply {
        java.srcDir(shared.map { it.dir("java") })
        assets.srcDir(shared.map { it.dir("assets") })
        // WuOS's resources (fonts, the keyboard's languages): what WuPad does not use is left out at build.
        res.srcDir("../app/src/main/res")
    }

    // The same key as WuOS (GitHub secrets in CI): WuOS knows WuPad as one of ours.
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "../app/proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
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
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

tasks.named("preBuild") { dependsOn(shareKeyboard) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // « Rejoindre la Tour »'s QR code (only ZXing's encoder is kept by R8).
    implementation("com.google.zxing:core:3.5.4")
}
