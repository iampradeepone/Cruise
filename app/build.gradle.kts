import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

// The private release key lives outside the project, in ~/.cruise-release/keystore.properties (or the
// file named by -PcruiseKeystore=...). Without it, release builds are made but left unsigned.
val releaseKey = (findProperty("cruiseKeystore") as String?)?.let(::file)
    ?: file("${System.getProperty("user.home")}/.cruise-release/keystore.properties")
val releaseProps = Properties().apply { if (releaseKey.exists()) releaseKey.inputStream().use(::load) }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.cruise.drivelog"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.cruise.drivelog"
        minSdk = 29
        targetSdk = 36
        versionCode = 12
        versionName = "1.0.1"
    }

    signingConfigs {
        // A shared test key, so a new test build installs over the old one and keeps your drives.
        // It is not secret. The version you share with others needs its own private key.
        getByName("debug") {
            storeFile = rootProject.file("test.keystore")
            storePassword = "android"
            keyAlias = "cruise-test"
            keyPassword = "android"
        }
        if (releaseKey.exists()) create("release") {
            storeFile = file(releaseProps.getProperty("storeFile"))
            storePassword = releaseProps.getProperty("storePassword")
            keyAlias = releaseProps.getProperty("keyAlias")
            keyPassword = releaseProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
        }
        release {
            // R8: removes unused code and resources and shortens names. Rules in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKey.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// APKs are named Cruise-<version>-<build type>.apk, e.g. Cruise-1.0-release.apk.
android.applicationVariants.all {
    val name = "${rootProject.name}-${android.defaultConfig.versionName}-${buildType.name}.apk"
    outputs.all { (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = name }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    implementation("androidx.work:work-runtime:2.10.0")
    implementation("org.maplibre.gl:android-sdk:11.8.0")

    testImplementation("junit:junit:4.13.2")
}
