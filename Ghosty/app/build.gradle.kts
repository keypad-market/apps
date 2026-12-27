plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.ghosty"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.ghosty"
        minSdk = 30
        targetSdk = 37
        versionCode = 3
        versionName = "1.2"
        manifestPlaceholders["label"] = "Ghosty"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Ghosty test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Ghosty test"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}