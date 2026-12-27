plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.lampoffour"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.lampoffour"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Lamp of Four"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Lamp of Four test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone, in place of the debug build: gradlew assembleRelease -PtestCopy
            if (providers.gradleProperty("testCopy").isPresent) {
                applicationIdSuffix = ".test"
                manifestPlaceholders["label"] = "Lamp of Four test"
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

// The tests read the tables, so a change there has to run them again.
tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets")
    inputs.property("runs", System.getenv("LAMP_RUNS") ?: "")
    inputs.property("keys", System.getenv("LAMP_KEYS") ?: "")
    inputs.property("depths", System.getenv("LAMP_DEPTHS") ?: "")
}
