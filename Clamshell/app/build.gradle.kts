plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.clamshell"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.clamshell"
        minSdk = 30
        targetSdk = 29 // as Zip Tie: from 30 on Android hides the files in Download and the other shared folders
        versionCode = 2
        versionName = "1.1"
        manifestPlaceholders["label"] = "Clamshell"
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
            manifestPlaceholders["label"] = "Clamshell test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Clamshell test"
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
