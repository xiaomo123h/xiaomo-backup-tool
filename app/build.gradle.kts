plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "r2ixzp.toolkit"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "r2ixzp.toolkit"
        minSdk = 26
        targetSdk = 34
        versionCode = 1168
        versionName = "1.2.31"
    }

    // 本地有 debug.keystore 时用它签名；其他人克隆后没有该文件则退回系统默认 debug 签名
    val localKeystore = rootProject.file("debug.keystore")
    signingConfigs {
        if (localKeystore.exists()) {
            create("projectDebug") {
                storeFile = localKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }
    buildTypes {
        val sign = if (localKeystore.exists()) signingConfigs.getByName("projectDebug")
        else signingConfigs.getByName("debug")
        release {
            isMinifyEnabled = false
            signingConfig = sign
        }
        debug {
            signingConfig = sign
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.github.topjohnwu.libsu:core:5.2.2")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.core:core-ktx:1.13.1")
}
