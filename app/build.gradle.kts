import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signing = file("signing.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "com.ptachlasp.praxis.companion"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ptachlasp.praxis.companion"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.3.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // A fixed key, so each new APK installs over the last one. It and its passwords are kept out of
        // the published source: without app/signing.properties the build is left unsigned (0.2.1).
        if (signing != null) create("sideload") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("sideload")?.let { signingConfig = it }
        }
        debug {
            signingConfigs.findByName("sideload")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true // for ScreensTest, which draws the real screens
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.javascriptengine:javascriptengine:1.1.1") // runs the lists (0.3.0)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.work:work-testing:2.9.1")
    // Stands in for JavaScriptEngine, which only exists on a phone.
    testImplementation("org.graalvm.polyglot:polyglot:24.1.1")
    testImplementation("org.graalvm.js:js-community:24.1.1")
    testImplementation("org.json:json:20240303")
    // SandboxEngineTest, for a phone or an emulator: gradle connectedDebugAndroidTest
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
