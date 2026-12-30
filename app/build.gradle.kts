import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.calc.pvt"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.calc.pvt"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "0.02"
        @Suppress("DEPRECATION")
        resourceConfigurations += listOf("en")
    }

    signingConfigs {
        create("release") {
            val signingPropsFile = rootProject.file("keystore/signing.properties")
            if (signingPropsFile.exists()) {
                val props = Properties().apply {
                    signingPropsFile.inputStream().use { load(it) }
                }
                val storeFileName = props.getProperty("storeFile", "calc_pvt_release.jks")
                storeFile = rootProject.file("keystore/$storeFileName")
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            isJniDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf(
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "**/*.kotlin_builtins",
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "META-INF/LICENSE*",
                "META-INF/**/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/**/NOTICE*",
                "META-INF/version-control-info.textproto",
                "META-INF/com/android/build/gradle/**"
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.biometric)

    testImplementation(libs.junit)
}
