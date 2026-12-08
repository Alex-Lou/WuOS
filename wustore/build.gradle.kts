plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Wu Store on its own: WuOS's store, for a phone without WuOS. Not a copy: the
// store's files (its screens, the catalogue, the installs, the night's updates,
// the look) are taken from app/ at each build (shareStore below), so every change
// to WuOS's Wu Store is in this one too. What differs is its StoreHost (src/, app.wustore).
val ciBuildNumber = (findProperty("buildNumber") as String?)?.toIntOrNull()
val buildNumber = ciBuildNumber ?: 1

val shared = layout.buildDirectory.dir("shared")

val shareStore by tasks.registering(Sync::class) {
    from("../app/src/main/java") {
        include(
            // The store: its choices, its work, the installs and the night's updates.
            "app/wuos/apps/Store.kt",
            "app/wuos/apps/StoreHost.kt",
            "app/wuos/apps/StoreModel.kt",
            "app/wuos/apps/StoreVersions.kt",
            "app/wuos/apps/OwnerTools.kt",
            "app/wuos/apps/InstallRun.kt",
            "app/wuos/apps/InstallFlow.kt",
            "app/wuos/apps/InstallSteps.kt",
            "app/wuos/apps/InstallNet.kt",
            "app/wuos/apps/Installer.kt",
            "app/wuos/apps/Installed.kt",
            "app/wuos/apps/BubbleShapes.kt",
            "app/wuos/apps/AndroidPage.kt",
            "app/wuos/apps/AppStop.kt",
            "app/wuos/apps/OwnApp.kt",
            "app/wuos/apps/Catalog.kt",
            "app/wuos/apps/Family.kt",
            "app/wuos/apps/FamilyTrust.kt",
            "app/wuos/apps/AutoUpdate.kt",
            "app/wuos/apps/AutoUpdateRun.kt",
            "app/wuos/dash/Journal.kt",
            "app/wuos/dash/Signed.kt",
            "app/wuos/home/Layout.kt",
            "app/wuos/home/Prefs.kt",
            "app/wuos/home/JsonStore.kt",
            "app/wuos/look/Look.kt",
            "app/wuos/system/CrashJournal.kt",
            // Its screens and WuOS's look (colours, fonts, cards, buttons, the install card).
            "app/wuos/ui/StoreScreen.kt",
            "app/wuos/ui/StorePage.kt",
            "app/wuos/ui/StorePc.kt",
            "app/wuos/ui/StoreOwner.kt",
            "app/wuos/ui/InstallPanel.kt",
            "app/wuos/ui/Basics.kt",
            "app/wuos/ui/Paws.kt",
            "app/wuos/ui/Theme.kt",
            "app/wuos/ui/TextMenu.kt",
            // The emergency control (docs/controle-urgence.md): off until this phone joins the Tower.
            "app/wuos/control/**",
            "app/wuos/ui/JoinTower.kt",
        )
        into("java")
    }
    into(shared)
}

android {
    // The same namespace as WuOS: the shared files read app.wuos.R (fonts, icons) and app.wuos.BuildConfig.
    namespace = "app.wuos"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.wustore"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
        buildConfigField("boolean", "FROM_CI", (ciBuildNumber != null).toString())
    }

    sourceSets["main"].apply {
        java.srcDir(shared.map { it.dir("java") })
        // WuOS's resources (fonts, our apps' icons): what Wu Store does not use is left out at build.
        res.srcDir("../app/src/main/res")
    }

    // Its own key (GitHub secrets in CI), not WuOS's: a key lost or leaked touches one app only.
    // Without them (a local build), the debug key.
    val keystorePath = System.getenv("WUSTORE_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("WUSTORE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WUSTORE_KEY_ALIAS")
                keyPassword = System.getenv("WUSTORE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "../app/proguard-rules.pro")
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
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

tasks.named("preBuild") { dependsOn(shareStore) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // « Rejoindre la Tour »'s QR code (only ZXing's encoder is kept by R8).
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
}
