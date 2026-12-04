plugins {
    id("com.android.application")
}

// One recommended scope source for modern metadata, legacy array and visibility queries.
val scopeFile = layout.projectDirectory.file("src/main/resources/META-INF/xposed/scope.list")
val recommendedScopes = scopeFile.asFile.readLines().map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }.distinct()
require(recommendedScopes.contains("system"))
val generatedScopeRes = layout.buildDirectory.dir("generated/scopeRes")
val generatedScopeManifest = layout.buildDirectory.file("generated/scopeManifest/AndroidManifest.xml")
val manifestTemplate = layout.projectDirectory.file("src/main/AndroidManifest.xml")
val generateScopeManifest by tasks.registering {
    inputs.file(scopeFile)
    inputs.file(manifestTemplate)
    outputs.file(generatedScopeManifest)
    doLast {
        val queries = "<queries>" + recommendedScopes.filter { it != "system" }
            .joinToString("") { "<package android:name=\"$it\" />" } + "</queries>"
        val out = generatedScopeManifest.get().asFile
        out.parentFile.mkdirs()
        out.writeText(manifestTemplate.asFile.readText().replace("<!-- RECOMMENDED_SCOPE_QUERIES -->", queries))
    }
}
val generateScopeResources by tasks.registering {
    inputs.file(scopeFile)
    outputs.dir(generatedScopeRes)
    doLast {
        val out = generatedScopeRes.get().file("values/recommended_scope.xml").asFile
        out.parentFile.mkdirs()
        out.writeText("<resources><array name=\"xposed_scope\">" +
            recommendedScopes.joinToString("") { "<item>${if (it == "system") "android" else it}</item>" } +
            "</array></resources>")
    }
}

android {
    namespace = "com.xiaokan.qzgflp"
    compileSdk = 36

    defaultConfig {
        // User-required stable Android application ID: do not change for test builds.
        applicationId = "Forinxy.unblock.screenshort"
        minSdk = 28
        targetSdk = 36
        versionCode = 190
        versionName = "1.9.0-wildcard-lsposed-only"
    }

    // Optional stable DEBUG key. Keep it outside the repository; never use it for production.
    signingConfigs {
        getByName("debug") {
            val stableKey = providers.environmentVariable("FORINXY_DEBUG_KEYSTORE").orNull
            if (!stableKey.isNullOrBlank()) {
                storeFile = file(stableKey)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    sourceSets.getByName("main") {
        res.srcDir(generatedScopeRes)
        manifest.srcFile(generatedScopeManifest)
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

 tasks.named("preBuild") { dependsOn(generateScopeResources, generateScopeManifest) }
