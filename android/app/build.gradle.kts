plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The desktop app's Cargo.toml is the single source of the version.
val appVersion = rootDir.resolve("../Cargo.toml").readLines()
    .first { it.startsWith("version") }.substringAfter('"').substringBefore('"')
val keystore: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "io.github.katibang.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.katibang.app"
        minSdk = 26
        targetSdk = 36
        versionName = appVersion
        versionCode = appVersion.split('.').fold(0) { code, part -> code * 100 + part.toInt() }
    }

    // Both apps read the same timetable files.
    sourceSets.getByName("main").assets.directories.add("../../data")

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures.compose = true
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.04.01")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.material:material-icons-extended")
    testImplementation("junit:junit:4.13.2")
    // Renders real screens on the JVM, for design review without a device.
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.59.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.59.0")
    testImplementation(bom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Android ships org.json; unit tests on the JVM need a real implementation.
    testImplementation("org.json:json:20250517")
}

tasks.withType<Test>().configureEach {
    providers.gradleProperty("shots").orNull?.let {
        systemProperty("shots", it)
        systemProperty("roborazzi.test.record", "true")
    }
}
