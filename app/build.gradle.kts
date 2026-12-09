plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val keyFile = file("release.jks")

android {
    namespace = "io.github.germanycode.deeptune"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.germanycode.deeptune"
        minSdk = 24
        targetSdk = 34
        versionCode = run
        versionName = "1.0.$run"
    }

    signingConfigs {
        create("stable") {
            if (keyFile.exists()) {
                storeFile = keyFile
                storePassword = System.getenv("KEYSTORE_PASS")
                keyAlias = "deeptune"
                keyPassword = System.getenv("KEYSTORE_PASS")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keyFile.exists()) signingConfigs.getByName("stable") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.media:media:1.7.0")
}
