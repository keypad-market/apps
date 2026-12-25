plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.puzzlebox"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.puzzlebox"
        minSdk = 30
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"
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

    buildTypes {
        release {
            optimization {
                enable = true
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
}