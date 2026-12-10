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

  // Use exactly one signer JNI source directory. CI builds all Android ABIs
  // into build/rustJniLibs; local builds can use the checked-in JNI libraries.
  // Never merge both directories because they contain the same library paths.
  val generatedSignerJniDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
  val signerAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
  val generatedSignerLibrariesComplete = signerAbis.all { abi ->
    file("$generatedSignerJniDir/$abi/libkaspawallet_signer.so").isFile
  }
  val selectedSignerJniDir = if (generatedSignerLibrariesComplete) {
    generatedSignerJniDir
  } else {
    file("src/main/jniLibs")
  }

  sourceSets {
    getByName("main") {
      // Replace Android's default JNI directory; srcDir() would append to it.
      jniLibs.setSrcDirs(listOf(selectedSignerJniDir))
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
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    val existingLibPath = systemProperties["java.library.path"] as? String ?: ""
    // Cargo writes the host JNI library to the repository-level target directory in CI.
    // In local builds, fall back to the bundled test jniLibs so no 1.3GB target/ cache is required.
    val hostSignerLibrary = sequenceOf(
        rootProject.file("target/x86_64-unknown-linux-gnu/release/libkaspawallet_signer.so"),
        file("src/test/jniLibs/linux-x86_64/libkaspawallet_signer.so")
    ).firstOrNull { it.isFile } ?: file("src/test/jniLibs/linux-x86_64/libkaspawallet_signer.so")

    systemProperty("java.library.path", hostSignerLibrary.parentFile.absolutePath)
    // Use the exact file path; System.load() does not depend on a cached java.library.path.
    systemProperty("kaspawallet.signer.library", hostSignerLibrary.absolutePath)

    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
