plugins {
    alias(libs.plugins.android.application)
}

// The fake mail server on the PC, reached over USB. A release build only offers it with -PfakeServer.
val fakeServer = providers.gradleProperty("fakeServer").isPresent

android {
    namespace = "io.github.djmcc34.mailslot"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.mailslot"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Mail Slot"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        resValues = true
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Mail Slot debug"
            resValue("bool", "fake_server", "true")
        }
        release {
            optimization {
                enable = true
            }
            resValue("bool", "fake_server", "$fakeServer")
            if (fakeServer) {
                applicationIdSuffix = ".testrelease"
                manifestPlaceholders["label"] = "Mail Slot test"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.angus.mail)
    testImplementation(libs.greenmail)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
