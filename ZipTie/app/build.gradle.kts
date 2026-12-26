plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.ziptie"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.ziptie"
        minSdk = 30
        // Android 10's rules: only with them does the storage permission cover all shared files. See docs/notes.md.
        targetSdk = 29
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Zip Tie"
        testInstrumentationRunner = "io.github.djmcc34.ziptie.PhoneTest"
        ndk {
            // The only processor type of the phone this is for.
            abiFilters += "armeabi-v7a"
        }
    }
    ndkVersion = "29.0.14206865"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        jniLibs.useLegacyPackaging = true // compressed in the APK
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Zip Tie test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Zip Tie test"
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
