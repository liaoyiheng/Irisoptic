plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.irisoptic.spiderhost"
    compileSdk = 35

    defaultConfig {
        minSdk = 23
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")

    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("org.jsoup:jsoup:1.17.2")
    api("com.google.code.gson:gson:2.10.1")
    api("org.nanohttpd:nanohttpd:2.3.1")
    api("org.apache.commons:commons-lang3:3.14.0")

    testImplementation("junit:junit:4.13.2")
}
