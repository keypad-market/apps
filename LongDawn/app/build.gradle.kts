plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.longdawn"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.longdawn"
        minSdk = 30
        targetSdk = 37
        versionCode = 14
        versionName = "1.3"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real game
        }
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