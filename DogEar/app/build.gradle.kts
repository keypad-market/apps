plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.djmcc34.dogear"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.dogear"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Dog Ear"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Dog Ear test"
        }
        release {
            optimization {
                enable = true
            }
            // An optimized copy for trying on the phone: gradlew assembleRelease -PtestCopy, or -PtestCopy=lab for one next to it.
            val testCopy = providers.gradleProperty("testCopy").orNull
            if (testCopy != null) {
                val name = testCopy.ifEmpty { "test" }
                applicationIdSuffix = ".$name"
                manifestPlaceholders["label"] = "Dog Ear $name"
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
    implementation(project(":shared"))
    testImplementation(libs.junit)
}
