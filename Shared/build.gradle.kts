// The list screen and dialogs of Dog Ear and Zip Tie. Each app includes this folder in its own build.
plugins {
    alias(libs.plugins.android.library)
}

layout.buildDirectory = rootProject.layout.projectDirectory.dir("build/shared") // so two apps can be built at once

android {
    namespace = "io.github.djmcc34.shared"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 30
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
