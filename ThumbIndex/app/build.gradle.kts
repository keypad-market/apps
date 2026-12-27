plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.thumbindex"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.thumbindex"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Thumb Index"
    }
    androidResources {
        noCompress += "bin" // so that it can be read in place
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Thumb Index test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Thumb Index test"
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
