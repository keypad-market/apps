plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.tinypoet"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.tinypoet"
        minSdk = 30
        targetSdk = 37
        versionCode = 3
        versionName = "1.2"
        manifestPlaceholders["label"] = "Tiny Poet"
    }
    androidResources {
        noCompress += "bin" // the model is read straight from the APK
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Tiny Poet test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Tiny Poet test"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    lint {
        disable += "ExpiredTargetSdkVersion" // about Google Play
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":shared"))
    testImplementation(libs.junit)
}
