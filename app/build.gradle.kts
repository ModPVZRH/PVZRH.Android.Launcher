import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// CI version: auto-increment locally, or use -PciVersion from GitHub Actions
val ciVersionFile = rootProject.file("ci-version.txt")
val isBuildInvocation = gradle.startParameter.taskNames.any {
    it.contains("assemble", ignoreCase = true) || it.contains("build", ignoreCase = true)
}
val ciBuildNumber: Int = if (project.hasProperty("ciVersion")) {
    // CI: use provided version, do NOT write back
    project.property("ciVersion").toString().toIntOrNull()
        ?: (ciVersionFile.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 181)
} else {
    // Local: auto-increment
    val stored = ciVersionFile.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 1
    if (isBuildInvocation) {
        (stored + 1).also { ciVersionFile.writeText(it.toString()) }
    } else {
        stored
    }
}

val pineRevision = "3f45292"
val frameworkAssets = layout.buildDirectory.dir("generated/frameworkAssets")
val unityJni = layout.buildDirectory.dir("generated/unityJni")
val runtimeAssets = listOf("BepInEx.Android.zip", "dotnet.zip", "PVZRH.LauncherUi.dll")
val generateFrameworkManifest by tasks.registering {
    val assets = layout.projectDirectory.dir("src/main/assets")
    val unityArchive = assets.file("unstrip.lib.zip")
    inputs.files(runtimeAssets.map { assets.file(it) })
    inputs.file(unityArchive)
    outputs.dir(frameworkAssets)
    outputs.dir(unityJni)
    doLast {
        fun digest(input: java.io.InputStream): String = input.use {
            val hash = MessageDigest.getInstance("SHA-256")
            val bytes = ByteArray(128 * 1024)
            while (true) {
                val count = it.read(bytes)
                if (count < 0) break
                hash.update(bytes, 0, count)
            }
            hash.digest().joinToString("") { b -> "%02x".format(b) }
        }
        val lines = mutableListOf<String>()
        runtimeAssets.forEach { name ->
            val asset = assets.file(name).asFile
            lines.add("$name\t${asset.length()}\t${digest(asset.inputStream())}\t-")
            if (name.endsWith(".zip")) ZipFile(asset).use { zip ->
                val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
                check(entries.isNotEmpty()) { "Empty archive $name" }
                val names = mutableSetOf<String>()
                entries.sortedBy { it.name }.forEach { entry ->
                    val path = entry.name.replace('\\', '/')
                    check(path.split('/').none { it in listOf("", ".", "..") } &&
                        path.none { it.isISOControl() } && names.add(path)) { "Invalid $name entry $path" }
                    lines.add("$name\t${entry.size}\t${digest(zip.getInputStream(entry))}\t$path")
                }
                when (name) {
                    "BepInEx.Android.zip" -> check(names.containsAll(listOf("config/BepInEx.cfg",
                        "core/BepInEx.Core.dll", "core/BepInEx.Unity.IL2CPP.dll", "core/Il2CppInterop.Runtime.dll",
                        "core/Il2CppInterop.HarmonySupport.dll"))) { "Incomplete framework" }
                    "dotnet.zip" -> check("System.Private.CoreLib.dll" in names &&
                        names.count { it.endsWith(".dll") } >= 100) { "Incomplete .NET runtime" }
                }
            }
        }
        // Install the executable with the APK. Symbols are data and must never be loaded as JNI.
        ZipFile(unityArchive.asFile).use { zip ->
            val files = mapOf(
                "libunity.so" to unityJni.get().file("arm64-v8a/libunity.so").asFile,
                "libunity.sym.so" to frameworkAssets.get().file("libunity.sym.so").asFile
            )
            check(zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList().sorted() ==
                files.keys.sorted()) { "Unexpected unstrip.lib.zip contents" }
            files.forEach { (name, dest) ->
                dest.parentFile.mkdirs()
                zip.getInputStream(zip.getEntry(name)).use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                }
                lines.add("$name\t${dest.length()}\t${digest(dest.inputStream())}\t-")
            }
        }
        val output = frameworkAssets.get().file("launcher-assets.tsv").asFile
        output.parentFile.mkdirs()
        output.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
tasks.named("preBuild") { dependsOn(generateFrameworkManifest) }

android {
    sourceSets.getByName("main").assets.srcDir(frameworkAssets)
    sourceSets.getByName("main").jniLibs.srcDir(unityJni)
    androidResources { ignoreAssetsPatterns.addAll(listOf("2022.3.62.zip", "unstrip.lib.zip")) }
    namespace = "com.bepinex.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pvzrh.android.launcher"
        minSdk = 28
        targetSdk = 35
        versionCode = ciBuildNumber
        versionName = "1.2.0-ci.$ciBuildNumber"
        buildConfigField("String", "PINE_VERSION", "\"0.3.0+$pineRevision\"")

        ndk {
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DANDROID_PLATFORM=android-28"
                )
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    ndkVersion = "27.0.12077973"

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
            isJniDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        // lifecycle-runtime-lint's NullSafeMutableLiveData detector was built when
        // KaCallableMemberCall was an interface. Kotlin 2.2 makes it a class, so the
        // detector crashes lintVitalAnalyzeRelease. Newer lifecycle builds that fix
        // this require compileSdk 37 and AGP 9.
        disable += "NullSafeMutableLiveData"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libunity.so"
        }
    }
}

dependencies {
    // Compose BOM - manages all Compose library versions
    val composeBom = platform("androidx.compose:compose-bom:2025.11.00")
    implementation(composeBom)

    // Compose UI
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")

    // Activity & Core
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.8.4")

    // Window Size Class — adaptive layout breakpoints
    implementation("androidx.compose.material3.adaptive:adaptive:1.0.0")
    implementation("androidx.window:window:1.3.0")

    // AppCompat (DayNight theme support)
    implementation("androidx.appcompat:appcompat:1.7.0")

    // Liquid glass surfaces. 1.0.0 is the newest Android artifact this toolchain can compile.
    // https://github.com/Kyant0/AndroidLiquidGlass
    implementation("io.github.kyant0:backdrop:1.0.0")

    // Kotlin Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Pine core with upstream ART fixes. See tools/build_pine.py for the pinned source and build.
    implementation(files("libs/pine-core-$pineRevision.aar"))

    // Shizuku — privileged shell/root access for Android 15+ save management
    val shizukuVersion = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20180813")
}
