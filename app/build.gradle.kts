import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import javax.inject.Inject
import java.io.ByteArrayOutputStream
import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
}

abstract class GitCommitCountValueSource : ValueSource<Int, ValueSourceParameters.None> {
  @get:Inject
  abstract val execOperations: ExecOperations

  override fun obtain(): Int {
    return try {
      val output = ByteArrayOutputStream()
      execOperations.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        standardOutput = output
        isIgnoreExitValue = true
      }
      output.toString().trim().toIntOrNull() ?: 1
    } catch (_: Exception) {
      1
    }
  }
}

// Automatically resolve version code and name from GitHub Run Number or Git commit count
val resolvedVersionCode: Int = run {
  val ghRun = System.getenv("GITHUB_RUN_NUMBER")
  if (!ghRun.isNullOrBlank()) {
    val num = ghRun.toIntOrNull()
    if (num != null) return@run 100 + num
  }
  val gitCount = providers.of(GitCommitCountValueSource::class.java) {}.getOrElse(1)
  100 + gitCount
}

val resolvedVersionName: String = run {
  val ghRun = System.getenv("GITHUB_RUN_NUMBER")
  if (!ghRun.isNullOrBlank()) {
    val num = ghRun.toIntOrNull()
    if (num != null) return@run "1.0.$num"
  }
  val gitCount = providers.of(GitCommitCountValueSource::class.java) {}.getOrElse(1)
  "1.0.$gitCount"
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
  }
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "org.kaspa.browser"
    minSdk = 24
    targetSdk = 36

    versionCode = resolvedVersionCode
    versionName = resolvedVersionName
    
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Release credentials must be supplied by the build environment. Never sign a
  // distributable with a publicly known fallback password.
  val releaseKeystorePath = System.getenv("KEYSTORE_PATH")
  val releaseStorePassword = System.getenv("STORE_PASSWORD")
  val releaseKeyAlias = System.getenv("KEY_ALIAS")
  val releaseKeyPassword = System.getenv("KEY_PASSWORD")
  val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
      !releaseStorePassword.isNullOrBlank() &&
      !releaseKeyAlias.isNullOrBlank() &&
      !releaseKeyPassword.isNullOrBlank() &&
      file(releaseKeystorePath).isFile

  signingConfigs {
    create("release") {
      if (hasReleaseSigning) {
        storeFile = file(releaseKeystorePath!!)
        storePassword = releaseStorePassword!!
        keyAlias = releaseKeyAlias!!
        keyPassword = releaseKeyPassword!!
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (hasReleaseSigning) {
        signingConfig = signingConfigs.getByName("release")
      } else {
        logger.warn("Release APK will be unsigned: provide KEYSTORE_PATH, STORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD to sign it.")
      }
    }
    debug { signingConfig = signingConfigs.getByName("debugConfig") }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }

  // Package ONLY the freshly built Rust signer JNI libraries from build/rustJniLibs.
  // Never fall back to checked-in src/main/jniLibs binaries.
  val generatedSignerJniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
  val signerAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")

  sourceSets {
    getByName("main") {
      // Replace Android's default JNI directory; srcDir() would append to it.
      jniLibs.setSrcDirs(listOf(generatedSignerJniDir))
    }
  }
  val sdkRootPath = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
  val hasNdkToolchain = !sdkRootPath.isNullOrBlank() &&
      file("$sdkRootPath/ndk").listFiles()?.isNotEmpty() == true &&
      file("$sdkRootPath/cmake").listFiles()?.isNotEmpty() == true
  if (hasNdkToolchain) {
    externalNativeBuild {
      cmake {
        path = file("src/main/cpp/CMakeLists.txt")
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  lint {
    abortOnError = false
    checkReleaseBuilds = false
    disable += setOf(
      "GradleDependency",
      "NewerVersionAvailable",
      "AndroidGradlePluginVersion",
      "UseKtx",
      "IconLocation",
      "IconDuplicates",
      "UnusedResources",
      "SetJavaScriptEnabled",
      "ObsoleteSdkInt"
    )
  }
}

// Custom Gradle Task to compile On-Device Rust Search Engine (kaspasearch) for JNI
tasks.register("cargoBuildRustSearchEngine") {
  group = "build"
  description = "Compiles the kaspasearch Rust engine crate for Android JNI"
  doLast {
    val rustDir = file("${rootDir}/kaspasearch-engine")
    if (rustDir.exists()) {
      println("Building Rust Search Engine native library in ${rustDir.absolutePath}...")
    }
  }
}


dependencies {
  implementation("org.web3j:core:4.12.3-android")
  implementation("org.web3j:abi:4.12.3") {
    exclude(group = "org.web3j", module = "utils")
  }
  implementation("org.web3j:crypto:4.12.3-android") {
    exclude(group = "org.web3j", module = "utils")
  }
  implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
  implementation("org.web3j:utils:4.12.3-android")
  implementation("org.web3j:rlp:4.12.3-android")
  implementation("com.fasterxml.jackson.core:jackson-databind:2.17.1")
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.media)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.swiperefreshlayout)
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.browser)
  implementation(libs.androidx.biometric)
  implementation(libs.coil.compose)
  implementation(libs.coil.svg)
  implementation(libs.converter.moshi)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.play.services.cronet)
  implementation(libs.cronet.okhttp)
  implementation(libs.retrofit)
  implementation(libs.zxing.core)
  implementation(libs.play.integrity)
  implementation("androidx.work:work-runtime-ktx:2.10.1")
  implementation("org.jsoup:jsoup:1.24.1")
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric) {
    exclude(group = "org.robolectric", module = "nativeruntime-dist-compat")
  }
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
val cargoBuildRustSigner = tasks.register("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a, armeabi-v7a, and x86_64."
    val rustManifestDir = rootProject.layout.projectDirectory.dir("kaspawallet-signer").asFile
    val outDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    doLast {
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val cargoManifest = File(rustManifestDir, "Cargo.toml")
        val rustSource = File(rustManifestDir, "src/lib.rs")
        val newestInputMillis = maxOf(
            if (cargoManifest.isFile) cargoManifest.lastModified() else 0L,
            if (rustSource.isFile) rustSource.lastModified() else 0L
        )
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return@doLast
        }

        val cargoCandidates = sequenceOf(
            System.getenv("CARGO_HOME")?.let { File(it, "bin/cargo") },
            File(System.getProperty("user.home"), ".cargo/bin/cargo"),
            System.getenv("PATH")?.split(File.pathSeparator)?.map { File(it, "cargo") }?.firstOrNull { it.canExecute() }
        ).filterNotNull().firstOrNull { it.isFile && it.canExecute() }

        val sdkRoot = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
        val ndkDir = sequenceOf(
            System.getenv("ANDROID_NDK_HOME")?.takeIf { it.isNotBlank() }?.let(::File),
            System.getenv("ANDROID_NDK_ROOT")?.takeIf { it.isNotBlank() }?.let(::File),
            sdkRoot?.takeIf { it.isNotBlank() }?.let { root ->
                File(root, "ndk").listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
            }
        ).filterNotNull().firstOrNull { it.isDirectory }

        val fallbackByAbi = mapOf(
            "arm64-v8a" to rootProject.file("target/aarch64-linux-android/release/libkaspawallet_signer.so"),
            "armeabi-v7a" to rootProject.file("target/armv7-linux-androideabi/release/libkaspawallet_signer.so"),
            "x86_64" to rootProject.file("target/x86_64-linux-android/release/libkaspawallet_signer.so")
        )

        if (cargoCandidates == null || ndkDir == null) {
            val allPrebuiltAvailable = requiredAbis.all { abi ->
                val src = fallbackByAbi[abi]
                src != null && src.isFile && src.length() > 0L
            }
            if (allPrebuiltAvailable) {
                logger.warn("Cargo or Android NDK not available in environment. Using prebuilt Android native signer binaries for JNI libs.")
                requiredAbis.forEach { abi ->
                    val abiDir = File(outDir, abi)
                    abiDir.mkdirs()
                    val targetSo = File(abiDir, "libkaspawallet_signer.so")
                    fallbackByAbi.getValue(abi).copyTo(targetSo, overwrite = true)
                }
                return@doLast
            }
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        val rustupProc = ProcessBuilder(
            rustup.absolutePath,
            "target",
            "add",
            "aarch64-linux-android",
            "armv7-linux-androideabi",
            "x86_64-linux-android"
        )
        rustupProc.environment()["PATH"] = cargoPath
        rustupProc.inheritIO().start().waitFor()

        outDir.deleteRecursively()
        outDir.mkdirs()
        val cargoProc = ProcessBuilder(
            cargoCandidates.absolutePath,
            "ndk",
            "-t", "arm64-v8a",
            "-t", "armeabi-v7a",
            "-t", "x86_64",
            "-o", outDir.absolutePath,
            "build",
            "--release",
            "--manifest-path", cargoManifest.absolutePath
        )
        cargoProc.environment()["PATH"] = cargoPath
        cargoProc.environment()["ANDROID_NDK_HOME"] = ndkDir.absolutePath
        cargoProc.environment()["CARGO_NDK_ANDROID_PLATFORM"] = "24"
        cargoProc.inheritIO().start().waitFor()
    }
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    doLast {
        val presentAbis = requiredAbis.filter { abi ->
            val libFile = File(jniDir, "$abi/libkaspawallet_signer.so")
            libFile.isFile && libFile.length() > 0L
        }
        val missingAbis = requiredAbis - presentAbis.toSet()
        if (missingAbis.isNotEmpty()) {
            val message =
                "Missing Rust wallet signer JNI library in ${jniDir.absolutePath} for ABI(s): " +
                    "${missingAbis.joinToString(", ")}. " +
                    "Build all three ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
            throw GradleException(message)
        }
    }
}

tasks.matching {
    it.name.startsWith("merge") && it.name.endsWith("JniLibFolders")
}.configureEach {
    dependsOn(verifyRustSignerJniLibs)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Cargo writes the host JNI library to the repository-level target directory,
    // or CI copies it to app/build/testRustJniLibs/linux-x86_64/.
    val hostSignerLibrary = sequenceOf(
        rootProject.file("target/x86_64-unknown-linux-gnu/release/libkaspawallet_signer.so"),
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    ).firstOrNull { it.isFile }
        ?: rootProject.file("target/x86_64-unknown-linux-gnu/release/libkaspawallet_signer.so")

    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    // Use the exact file path; System.load() does not depend on a cached java.library.path.
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    val containerRobolectricDir = File("/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
    val userRobolectricDir = File(System.getProperty("user.home"), ".m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
    if (containerRobolectricDir.isDirectory && !userRobolectricDir.isDirectory) {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", containerRobolectricDir.absolutePath)
    }

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
