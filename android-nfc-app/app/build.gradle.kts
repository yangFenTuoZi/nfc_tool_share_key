import java.io.DataOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keysSourceFile = layout.projectDirectory.file("src/main/keydata/keys.txt")
val priorityKeysSourceFile = layout.projectDirectory.file("src/main/keydata/priority-keys.txt")
val compiledKeysAssets = layout.buildDirectory.dir("generated/compiledKeys/assets")
val compileKeysDatabase = tasks.register("compileKeysDatabase") {
    inputs.files(keysSourceFile, priorityKeysSourceFile)
    outputs.dir(compiledKeysAssets)

    doLast {
        val outputFile = compiledKeysAssets.get().file("keys.bin").asFile
        outputFile.parentFile.mkdirs()
        DataOutputStream(outputFile.outputStream().buffered()).use { output ->
            fun writeKey(key: String, source: String) {
                if (key.length != 12 || key.any { Character.digit(it, 16) < 0 }) {
                    throw GradleException("$source 不是 12 位十六进制密钥")
                }
                for (offset in key.indices step 2) {
                    val high = Character.digit(key[offset], 16)
                    val low = Character.digit(key[offset + 1], 16)
                    output.write((high shl 4) or low)
                }
            }

            val priorityKeys = priorityKeysSourceFile.asFile.readLines(Charsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            output.writeInt(priorityKeys.size)
            priorityKeys.forEachIndexed { index, key ->
                writeKey(key, "priority-keys.txt 第 ${index + 1} 行")
            }
            keysSourceFile.asFile.useLines(Charsets.UTF_8) { lines ->
                lines.forEachIndexed { index, line ->
                    val key = line.trim()
                    if (key.isBlank()) return@forEachIndexed
                    writeKey(key, "keys.txt 第 ${index + 1} 行")
                }
            }
        }
    }
}

android {
    sourceSets.getByName("main").assets.directories.add(
        compiledKeysAssets.get().asFile.absolutePath
    )
}

tasks.configureEach {
    if ((name.startsWith("merge") && name.endsWith("Assets")) || name.contains("lint", ignoreCase = true)) {
        dependsOn(compileKeysDatabase)
    }
}

android {
    namespace = "com.nfctool"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.nfctool"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom-alpha:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-navigation3:2.11.1")
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
