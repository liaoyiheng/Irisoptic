plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.irisoptic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.irisoptic.player"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    flavorDimensions += "formFactor"
    productFlavors {
        create("mobile") { dimension = "formFactor" }
        create("tv") { dimension = "formFactor" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    implementation(project(":feature-state"))
    implementation(project(":designsystem"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    "mobileImplementation"(project(":ui-mobile"))
    if (file("../ui-tv/build.gradle.kts").exists()) {
        "tvImplementation"(project(":ui-tv"))
    }
}
