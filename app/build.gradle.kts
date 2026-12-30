import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import javax.inject.Inject
import java.io.ByteArrayOutputStream
import java.io.File

abstract class RustlsPlatformVerifierVersion : ValueSource<String, RustlsPlatformVerifierVersion.Params> {
  interface Params : ValueSourceParameters {
    val lockFile: org.gradle.api.file.RegularFileProperty
  }

  override fun obtain(): String {
    val lines = parameters.lockFile.get().asFile.readLines()
    val nameIndex = lines.indexOfFirst { it.trim().startsWith("name = ") && it.contains("rustls-platform-verifier-android") }
    val version = if (nameIndex < 0) null else lines.drop(nameIndex + 1)
      .firstOrNull { it.trimStart().startsWith("version = ") }
      ?.substringAfter('"', "")
      ?.substringBefore('"', "")
      ?.takeIf { it.isNotEmpty() }
    return version ?: error("rustls-platform-verifier-android was not found in Cargo.lock")
  }
}

val rustlsPlatformVerifierVersion = providers.of(RustlsPlatformVerifierVersion::class.java) {
  parameters.lockFile.set(rootProject.layout.projectDirectory.file("Cargo.lock"))
}

configurations.configureEach {
  resolutionStrategy.eachDependency {
    if (requested.group == "org.rustls" && requested.name == "rustls-platform-verifier") {
      useVersion(rustlsPlatformVerifierVersion.get())
      because("Android verifier AAR must match the Cargo-locked rustls-platform-verifier-android version")
    }
  }
}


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
    minSdk = 28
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
  val signerAbis = listOf("arm64-v8a", "armeabi-v7a")

  sourceSets {
    getByName("main") {
      // Replace Android's default JNI directory; adding alone would retain checked-in binaries.
      jniLibs.directories.clear()
      jniLibs.directories.add(generatedSignerJniDir.absolutePath)
      // BloodView is built as an independent arm64-v8a shared library.
      jniLibs.directories.add(layout.buildDirectory.dir("bloodJniLibs").get().asFile.absolutePath)
    }
    java.srcDir(layout.buildDirectory.dir("generated/bloodAndroid/java"))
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

// Blood v0.0.27 Android View native UI. Upstream Java/C sources are staged from
// the pinned upstream commit by scripts/prepare-blood-android.sh.
val prepareBloodAndroid = tasks.register<Exec>("prepareBloodAndroid") {
  group = "build"
  description = "Stages the pinned official BloodView Java and Android C23/Vulkan sources."
  workingDir(rootProject.projectDir)
  commandLine("bash", "scripts/prepare-blood-android.sh")
  inputs.file(rootProject.file("scripts/prepare-blood-android.sh"))
  outputs.dir(layout.buildDirectory.dir("generated/bloodAndroid/java"))
  outputs.dir(rootProject.layout.projectDirectory.dir("blood/android_app/android"))
}

val buildBloodAndroid = tasks.register<Exec>("buildBloodAndroid") {
  group = "build"
  description = "Builds the Blood browser UI shared library for Android arm64-v8a."
  dependsOn(prepareBloodAndroid)
  workingDir(rootProject.projectDir)
  val outputFile = layout.buildDirectory.file("bloodJniLibs/arm64-v8a/libkazium_blood_browser.so").get().asFile
  doFirst {
    outputFile.parentFile.mkdirs()
    val ndk = System.getenv("ANDROID_NDK_HOME")
      ?: System.getenv("ANDROID_NDK_ROOT")
      ?: sdkRootPath?.let { File(it, "ndk/28.2.13676358").absolutePath }
    if (ndk.isNullOrBlank() || !File(ndk).isDirectory) {
      throw GradleException("Android NDK 28.2.13676358 is required to build BloodView.")
    }
    environment("ANDROID_NDK_HOME", ndk)
    environment("ANDROID_NDK_ROOT", ndk)
  }
  commandLine("bash", "scripts/build-blood-android.sh", outputFile.absolutePath)
  inputs.file(rootProject.file("blood/android_app/package.blood"))
  inputs.file(rootProject.file("blood/android_app/main.blood"))
  inputs.file(rootProject.file("scripts/build-blood-android.sh"))
  outputs.file(outputFile)
}

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}{BLOOD_BIN:-$(command -v blood || true)}"
      if [[ -z "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" || ! -x "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" ]]; then
        echo "::error::Blood compiler 0.0.27 not found. Install it or set BLOOD_BIN."
        exit 1
      fi
      "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" --version
      "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" pkg lock
      "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" check kazium_blood_browser.main
      "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}BLOOD" build kazium_blood_browser.main --emit cdylib --target android-arm64 -o "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}{outputFile.absolutePath}"
      test -s "${'

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
}{outputFile.absolutePath}"
    """.trimIndent()
  )
  doFirst {
    outputDir.mkdirs()
    val ndk = System.getenv("ANDROID_NDK_HOME")
      ?: System.getenv("ANDROID_NDK_ROOT")
      ?: sdkRootPath?.let { File(it, "ndk/28.2.13676358").absolutePath }
    if (ndk.isNullOrBlank() || !File(ndk).isDirectory) {
      throw GradleException("Android NDK 28.2.13676358 is required to build BloodView.")
    }
    environment("ANDROID_NDK_HOME", ndk)
    environment("ANDROID_NDK_ROOT", ndk)
  }
  inputs.file(rootProject.file("blood/android_app/package.blood"))
  inputs.file(rootProject.file("blood/android_app/main.blood"))
  outputs.file(outputFile)
}

tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("JavaWithJavac")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("compile") && name.endsWith("Kotlin")) dependsOn(prepareBloodAndroid)
  if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(buildBloodAndroid)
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
  implementation(libs.rustls.platform.verifier)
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
abstract class CargoBuildRustSignerTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustManifestDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputJniDir: DirectoryProperty

    @TaskAction
    fun buildNativeSigners() {
        val outDir = outputJniDir.get().asFile
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
        val cargoManifest = File(rustManifestDir.get().asFile, "Cargo.toml")
        val rustSource = File(rustManifestDir.get().asFile, "src/lib.rs")
        // Include every Rust source file and the workspace lockfile in the
        // freshness check. Watching only lib.rs misses edits to native_wallet.rs,
        // native_signer.rs, and other modules, allowing stale JNI binaries to be
        // packaged into a newly-built APK.
        val crateFiles = rustManifestDir.get().asFile.walkTopDown()
            .filter { it.isFile && (it.extension == "rs" || it.name == "Cargo.toml") }
            .toList()
        val workspaceLock = File(rustManifestDir.get().asFile.parentFile, "Cargo.lock")
        val newestInputMillis = (crateFiles + listOf(cargoManifest, rustSource, workspaceLock))
            .filter { it.isFile }
            .maxOfOrNull { it.lastModified() } ?: 0L
        val allUpToDate = requiredAbis.all { abi ->
            val so = File(outDir, "$abi/libkaspawallet_signer.so")
            so.isFile && so.length() > 0L && so.lastModified() >= newestInputMillis
        }
        if (allUpToDate) {
            return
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

        if (cargoCandidates == null || ndkDir == null) {
            throw GradleException(
                "Cannot build kaspawallet-signer: Cargo available=${cargoCandidates != null}, " +
                    "Android NDK available=${ndkDir != null}. Install Rust/rustup and the Android NDK. " +
                    "The signer libraries must be generated under app/build/rustJniLibs."
            )
        }

        outDir.mkdirs()
        // Cargo discovers subcommands (such as cargo-ndk) through PATH, not
        // relative to the cargo executable. Gradle/Android Studio/CI may locate
        // ~/.cargo/bin/cargo while omitting ~/.cargo/bin from PATH.
        val cargoBinDir = cargoCandidates.parentFile
        val inheritedPath = System.getenv("PATH").orEmpty()
        val cargoPath = if (inheritedPath.split(File.pathSeparator).contains(cargoBinDir.absolutePath)) {
            inheritedPath
        } else {
            cargoBinDir.absolutePath + File.pathSeparator + inheritedPath
        }

        fun runCargo(vararg args: String, ignoreExitValue: Boolean = false): Int {
            return execOperations.exec {
                environment("PATH", cargoPath)
                commandLine(cargoCandidates.absolutePath, *args)
                isIgnoreExitValue = ignoreExitValue
            }.exitValue
        }

        // Install the Rust standard-library targets explicitly. The Gradle task
        // must not assume that rustup targets configured by a separate CI step are
        // present in local Android Studio or other build environments.
        val rustup = File(cargoBinDir, "rustup").takeIf { it.isFile && it.canExecute() }
            ?: inheritedPath.split(File.pathSeparator)
                .map { File(it, "rustup") }
                .firstOrNull { it.isFile && it.canExecute() }
            ?: throw GradleException(
                "rustup was not found. Install Rust with rustup and ensure its bin directory is on PATH."
            )
        execOperations.exec {
            environment("PATH", cargoPath)
            commandLine(
                rustup.absolutePath,
                "target",
                "add",
                "aarch64-linux-android",
                "armv7-linux-androideabi",
            )
        }

        // Ensure the required subcommand exists. Do not silently skip the signer
        // build: verifyRustSignerJniLibs must only see real, freshly-built outputs.
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            logger.lifecycle("cargo-ndk is missing; installing it with cargo install cargo-ndk --locked.")
            runCargo("install", "cargo-ndk", "--locked")
        }
        if (runCargo("ndk", "--version", ignoreExitValue = true) != 0) {
            throw GradleException(
                "cargo-ndk is still unavailable after installation. Ensure ${cargoBinDir.absolutePath} is writable and on PATH."
            )
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        execOperations.exec {
            environment("PATH", cargoPath)
            environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
            environment("CARGO_NDK_ANDROID_PLATFORM", "24")
            commandLine(
                cargoCandidates.absolutePath,
                "ndk",
                "-t", "arm64-v8a",
                "-t", "armeabi-v7a",
                "-o", outDir.absolutePath,
                "build",
                "--release",
                "--manifest-path", cargoManifest.absolutePath
            )
        }
    }
}

val cargoBuildRustSigner = tasks.register<CargoBuildRustSignerTask>("cargoBuildRustSigner") {
    group = "build"
    description = "Compiles the kaspawallet-signer Rust crate for arm64-v8a and armeabi-v7a."
    rustManifestDir.set(rootProject.layout.projectDirectory.dir("kaspawallet-signer"))
    outputJniDir.set(layout.buildDirectory.dir("rustJniLibs"))
}

val verifyRustSignerJniLibs = tasks.register("verifyRustSignerJniLibs") {
    group = "verification"
    description = "Fails the build if build/rustJniLibs is missing any required kaspawallet_signer ABI."
    dependsOn(cargoBuildRustSigner)
    val jniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    val requiredAbis = listOf("arm64-v8a", "armeabi-v7a")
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
                    "Build both supported ABIs before assembling the app: " +
                    "cargo ndk -t arm64-v8a -t armeabi-v7a -o app/build/rustJniLibs build --release --manifest-path kaspawallet-signer/Cargo.toml"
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
    // Robolectric fetches android-all-instrumented at test runtime, outside Gradle's
    // dependency resolver. Use Google's Maven Central mirror so shared-runner HTTP 429
    // responses from repo.maven.apache.org do not fail otherwise-valid test classes.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )

    // Robolectric loads its native runtime from the unnamed module on the test JVM.
    jvmArgs("--enable-native-access=ALL-UNNAMED")

    // Isolate each test class in its own worker JVM so Robolectric sandboxes and plain
    // JUnit tests never try to load the native signer library into two ClassLoaders in
    // the same JVM process (which OpenJDK rejects with UnsatisfiedLinkError).
    forkEvery = 1

    // Tests must use the explicitly staged host signer produced by the CI native
    // build. Never fall back to target/ or a stale/prebuilt JNI binary.
    val hostSignerLibrary =
        layout.buildDirectory.file("testRustJniLibs/linux-x86_64/libkaspawallet_signer.so").get().asFile
    doFirst {
        if (!hostSignerLibrary.isFile || hostSignerLibrary.length() == 0L) {
            throw GradleException(
                "Required freshly-built host signer is missing: ${hostSignerLibrary.absolutePath}. " +
                    "Build kaspawallet-signer for x86_64-unknown-linux-gnu and stage it under " +
                    "app/build/testRustJniLibs/linux-x86_64/. No prebuilt fallback is permitted."
            )
        }
    }
    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
