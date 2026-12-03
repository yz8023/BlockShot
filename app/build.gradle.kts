plugins {
    id("com.android.application")
}

android {
    namespace = "com.xiaokan.qzgflp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.xiaokan.qzgflp.lab"
        minSdk = 28
        targetSdk = 36
        versionCode = 140
        versionName = "1.4.0-lab"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("io.github.libxposed:service:101.0.0") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
    compileOnly(files("libs/libxposed-api-102.0.0.jar", "libs/annotation-1.0.0.jar", "libs/xposed-api-82.jar"))
}
