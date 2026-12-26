import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// The owner's api_id and api_hash from my.telegram.org are in local.properties, which git ignores.
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val ownId = local.getProperty("telegram.apiId").orEmpty().trim()
val ownHash = local.getProperty("telegram.apiHash").orEmpty().trim()

// An optimized copy signed with the debug key, with its own data: -Pcopy=demo for made-up chats without a connection,
// -Pcopy=test for Telegram's test servers, -Pcopy=real for the real ones.
val copy = providers.gradleProperty("copy").orNull

android {
    namespace = "io.github.djmcc34.unofficialtelegram"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.djmcc34.unofficialtelegram"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["label"] = "Unofficial TG"
        ndk { abiFilters += "armeabi-v7a" }
    }

    buildFeatures {
        buildConfig = true
    }
    buildTypes {
        // Without an own api_id, the test servers get the sample one from TDLib's example. It is for testing only.
        fun com.android.build.api.dsl.ApplicationBuildType.servers(test: Boolean) {
            val sample = test && ownId.isEmpty()
            buildConfigField("boolean", "TEST_SERVERS", "$test")
            buildConfigField("boolean", "DEMO", "${copy == "demo"}")
            buildConfigField("int", "API_ID", if (sample) "94575" else ownId.ifEmpty { "0" })
            buildConfigField("String", "API_HASH", "\"" + (if (sample) "a3406de8d171bb422bb6ddf3bbd800e2" else ownHash) + "\"")
        }
        debug {
            applicationIdSuffix = ".test" // its own app, so testing never touches the real one
            manifestPlaceholders["label"] = "Unofficial TG debug"
            servers(test = true)
        }
        release {
            optimization {
                enable = true
            }
            servers(test = copy == "test" || copy == "demo")
            if (copy != null) {
                applicationIdSuffix = when (copy) { "demo" -> ".testdemo"; "test" -> ".testrelease"; else -> ".trial" }
                if (copy != "real") manifestPlaceholders["label"] = "Unofficial TG $copy"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    sourceSets {
        getByName("main") {
            java.directories.add("../tdlib/out/java")
            jniLibs.directories.add("../tdlib/out/jniLibs")
            if (copy == "demo") assets.directories.add("src/demo/assets") // a made-up photo and voice message
        }
    }
    packaging {
        jniLibs.useLegacyPackaging = true // packed: the APK is 10 MB instead of 17, and it starts equally fast
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    compileOnly(libs.annotation) // TDLib's own classes mention it
    testImplementation(libs.junit)
    testImplementation(libs.zxing) // reads our QR codes back
}
