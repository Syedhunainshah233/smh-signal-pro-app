plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ads are controlled by smh.ads in gradle.properties: off, test or real (see there).
// Debug builds never get real ads.
val adsMode = (findProperty("smh.ads") as String?) ?: "off"
require(adsMode in setOf("off", "test", "real")) { "smh.ads must be off, test or real, not '$adsMode'" }
val adsEnabled = adsMode != "off"
val realAds = adsMode == "real"

// Real IDs from the new AdMob account (pub-7604050653942088). Fill these in when the app
// is created in AdMob; a "real" build refuses to start while any of them is empty.
val admobAppReal = ""          // ca-app-pub-7604050653942088~xxxxxxxxxx
val unitAppOpenReal = ""       // ca-app-pub-7604050653942088/xxxxxxxxxx
val unitBannerHomeReal = ""    // ca-app-pub-7604050653942088/xxxxxxxxxx
val unitBannerChartReal = ""   // ca-app-pub-7604050653942088/xxxxxxxxxx
if (realAds) {
    require(listOf(admobAppReal, unitAppOpenReal, unitBannerHomeReal, unitBannerChartReal).all { it.startsWith("ca-app-pub-7604050653942088") }) {
        "smh.ads=real needs the real AdMob app ID and ad unit IDs in app/build.gradle.kts"
    }
}
val admobAppTest = "ca-app-pub-3940256099942544~3347511713"

android {
    namespace = "com.smhsignalpro.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.smhsignalpro.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "1.3.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["useTestStorageService"] = "true"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            val path = System.getenv("SMH_KEYSTORE_PATH")
            if (!path.isNullOrBlank() && file(path).exists()) {
                storeFile = file(path)
                storePassword = System.getenv("SMH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SMH_KEY_ALIAS")
                keyPassword = System.getenv("SMH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["admobAppId"] = admobAppTest
            buildConfigField("boolean", "ADS_ENABLED", adsEnabled.toString())
            buildConfigField("boolean", "REAL_ADS", "false")
            buildConfigField("String", "UNIT_APP_OPEN", "\"\"")
            buildConfigField("String", "UNIT_BANNER_HOME", "\"\"")
            buildConfigField("String", "UNIT_BANNER_CHART", "\"\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            manifestPlaceholders["admobAppId"] = if (realAds) admobAppReal else admobAppTest
            buildConfigField("boolean", "ADS_ENABLED", adsEnabled.toString())
            buildConfigField("boolean", "REAL_ADS", realAds.toString())
            buildConfigField("String", "UNIT_APP_OPEN", "\"$unitAppOpenReal\"")
            buildConfigField("String", "UNIT_BANNER_HOME", "\"$unitBannerHomeReal\"")
            buildConfigField("String", "UNIT_BANNER_CHART", "\"$unitBannerChartReal\"")
            val release = signingConfigs.getByName("release")
            if (release.storeFile != null) signingConfig = release
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    testOptions {
        unitTests.isReturnDefaultValues = false
        unitTests.all { it.maxHeapSize = "3g" }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
        // Version-age checks depend on the day the build runs, not on the code.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        xmlReport = true
        htmlReport = true
        textReport = true
        textOutput = file("build/reports/lint-results.txt")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    // The ads SDK pulls in the outdated fragment 1.1.0; Play flags it, so pin a current one.
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Ads: AdMob + consent (UMP) + Unity Ads through AdMob mediation (bidding).
    implementation("com.google.android.gms:play-services-ads:24.4.0")
    implementation("com.google.android.ump:user-messaging-platform:3.2.0")
    implementation("com.google.ads.mediation:unity:4.15.0.0")
    implementation("com.unity3d.ads:unity-ads:4.15.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.services:storage:1.5.0")
    androidTestUtil("androidx.test.services:test-services:1.5.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
