import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.haithamassoli.naqi"
    compileSdk {
        // 37.2: Compose foundation 1.14 (BOM 2026.11.01, material3 1.6) refuses to build against less.
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.haithamassoli.naqi"
        minSdk = 29
        targetSdk = 36
        versionCode = 32
        versionName = "1.9.0"

        // Base URL for the M3 model downloader's *converted* artifacts (the NSFW gate and htdemucs —
        // NudeNet carries its own public release URL). Empty by default: no host is published yet, and
        // ModelDownloader reports "no download source configured" rather than building a bogus request.
        // Set with -PnaqiModelBaseUrl=https://host/path (https only — cleartext is blocked at API 28+).
        buildConfigField("String", "NAQI_MODEL_BASE_URL", "\"${project.findProperty("naqiModelBaseUrl") ?: ""}\"")

        // The adb-only hooks — the soak autorun (`MainActivity.kt`) and the forced-interval E2E hook
        // (`FilterWorker.kt`) — used to be gated on BuildConfig.DEBUG, which tied them to a debuggable
        // build. The `benchmark` type below is non-debuggable *and* has to run them, so they get their
        // own field. Off here so the default for any build type is "no hooks"; the two types that want
        // them opt in explicitly.
        buildConfigField("boolean", "DEBUG_HOOKS", "false")
        // The Baseline Profile journeys' one way past the system file picker (BenchmarkPick.kt).
        // False everywhere except the two profiling variants below; never in release or `benchmark`.
        buildConfigField("boolean", "BENCHMARK_HOOKS", "false")

        // Cloud music removal and body analysis (server/naqi_modal.py). From local.properties or -P, never committed: the
        // key is the server's only gate against drive-by traffic. Empty URL = phone-only build.
        val local = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        fun prop(key: String) = (project.findProperty(key) ?: local.getProperty(key) ?: "").toString()
        buildConfigField("String", "NAQI_CLOUD_URL", "\"${prop("naqiCloudUrl")}\"")
        buildConfigField("String", "NAQI_CLOUD_KEY", "\"${prop("naqiCloudKey")}\"")

        // arm64-v8a only: ONNX Runtime ships a universal AAR (~108 MB of .so across 4 ABIs);
        // restrict to the one ABI we support.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    // Release signing reads four properties from ~/.gradle/gradle.properties (naqiStoreFile,
    // naqiStorePassword, naqiKeyAlias, naqiKeyPassword) so no secret ever lands in the repo.
    // Absent → no signingConfig is attached and assembleRelease produces an unsigned APK, which is
    // the honest outcome: a build that silently fell back to the debug key would be worse.
    val storeFilePath = project.findProperty("naqiStoreFile") as String?
    if (storeFilePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = project.property("naqiStorePassword") as String
                keyAlias = project.property("naqiKeyAlias") as String
                keyPassword = project.property("naqiKeyPassword") as String
            }
        }
    }

    buildTypes {
        // No applicationIdSuffix here on purpose. Debug keeps the plain `com.haithamassoli.naqi` id
        // that every device-verified adb command in the notes targets — the autorun `am start`, the
        // `pm grant`, the `run-as` staging route. Suffixing it would silently retarget all of them, and
        // `benchmark` below already carries its own suffix, so nothing in this change needs debug to move.
        debug {
            buildConfigField("boolean", "DEBUG_HOOKS", "true")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = false
            }
        }
        // docs/video-performance-plan-v2.md §4.1. Every performance number in the repo was taken from a
        // debuggable build. Native code (ORT, ML Kit, MediaCodec) does not care, but the Kotlin YUV
        // convert loop is 26 of the 70.5 analyze minutes on a film, and a tight numeric loop typically
        // gives back 1.3–2× once ART is allowed to optimise it. Nothing else in the plan can be ranked
        // until that number exists, so this type exists purely to re-take the baseline.
        //
        // Declared *after* `release` on purpose: initWith copies release's state as it stands at this
        // point in the script, so moving this block above it would silently measure a different
        // configuration. What it inherits that matters is `optimization { enable = false }` — benchmark
        // and release must be the same code, that being the entire point.
        create("benchmark") {
            initWith(getByName("release"))
            // Already false via release; stated anyway because it is the one property this build type
            // is for, and a reader must not have to go and check what release does.
            isDebuggable = false
            // Release signing reads four gradle properties that are usually absent, which would leave
            // this unsigned and therefore un-installable. The debug key is always present, so
            // `installBenchmark` always works — and which key signed it cannot affect a timing run.
            signingConfig = signingConfigs.getByName("debug")
            // Installs alongside debug/release, so a measurement run never has to uninstall the build
            // being used for anything else.
            // `-PnaqiBenchmarkSuffix=.bodyqa` installs a QA copy that leaves the usual benchmark alone.
            applicationIdSuffix = project.findProperty("naqiBenchmarkSuffix") as String? ?: ".benchmark"
            // The whole instrument. Without the autorun hook there is no way to start a job on a
            // non-debuggable build from adb, and the SOAK log lines never get emitted.
            buildConfigField("boolean", "DEBUG_HOOKS", "true")
        }
    }
    // The autorun hook is handed a path under /sdcard/Download and opens it directly, which needs the
    // READ_MEDIA_VIDEO that only the debug source set declares. The debug build's other route in —
    // `run-as <pkg> cp` into the internal files dir — does not exist on a non-debuggable APK, so
    // /sdcard/Download is the only way to stage a clip here and the permission has to be declared.
    // Pointed at debug's manifest rather than copied into a src/benchmark one: two copies of a
    // permission list is exactly the kind of thing that drifts. Still needs a one-off
    // `adb shell pm grant com.haithamassoli.naqi.benchmark android.permission.READ_MEDIA_VIDEO`.
    sourceSets.getByName("benchmark").manifest.srcFile("src/debug/AndroidManifest.xml")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true // BuildConfig.DEBUG_HOOKS gates the debug autorun + forced-interval E2E hooks
    }
    packaging {
        jniLibs {
            // TRUE, forced by youtubedl-android: it reads libpython.zip.so out of
            // applicationInfo.nativeLibraryDir, which holds no real files unless the libs are extracted
            // at install time. It was false for ONNX Runtime, on the belief that 16 KB-page support
            // needed in-APK alignment — it does not: 16 KB alignment is a property of the .so's own ELF
            // LOAD segments, and an extracted lib is mmap'd from the filesystem where APK zip alignment
            // is irrelevant. See docs/m4-packaging-spike.md. Cost: the libs are stored twice on device.
            useLegacyPackaging = true
        }
        resources {
            // youtubedl-android pulls in commons-compress + Jackson, which ship the same LICENSE/NOTICE
            // metadata paths. Nothing in the app reads them; first one wins.
            excludes += setOf("META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,DEPENDENCIES}")
        }
    }
}

// The in-app "Open source licenses" screen reads the repo's own NOTICE file, copied into assets by the
// build. Deliberately not a second copy pasted into strings.xml: two copies of an attribution list is
// exactly the kind of thing that silently drifts, and the one the user sees is the one that has to be
// right. A typed task rather than a bare Copy because AGP's Variant API needs a DirectoryProperty
// output to wire the task dependency itself.
abstract class CopyNoticeTask : DefaultTask() {
    @get:InputFile
    abstract val notice: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        notice.get().asFile.copyTo(outputDir.get().file("NOTICE").asFile, overwrite = true)
    }
}

val copyNotice = tasks.register<CopyNoticeTask>("copyNotice") {
    // NOTICE sits at the monorepo root, two levels above this Gradle project (apps/android).
    notice.set(rootProject.layout.projectDirectory.file("../../NOTICE"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(copyNotice, CopyNoticeTask::outputDir)
}

// Models are gitignored. A build without them looks healthy but cannot remove music or censor scenes.
abstract class VerifyModelsTask : DefaultTask() {
    @get:Internal abstract val modelsDir: DirectoryProperty

    @TaskAction fun verify() {
        val missing = listOf("genderage.onnx", "htdemucs_s26_f16.onnx", "nsfw_mnv2_140_int8.onnx", "yamnet.onnx", "yolo11n-seg.onnx", "spleeter-2stems.onnx")
            .filter { modelsDir.file(it).get().asFile.length() == 0L }
        check(missing.isEmpty()) { "Missing ONNX models: $missing. Run ./scripts/fetch-models.sh" }
    }
}
val verifyModels = tasks.register<VerifyModelsTask>("verifyModels") {
    modelsDir.set(layout.projectDirectory.dir("src/main/assets/models"))
}
tasks.named("preBuild") { dependsOn(verifyModels) }

// Baseline Profile (docs/performance.md). Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker),
// used with its author's permission. The committed profile in src/main/generated/baselineProfiles/ ships
// in every release APK through profileinstaller. Generating it needs a device and runs only when asked
// for (`:app:generateBaselineProfile`), never as part of assemble or the gate.
baselineProfile {
    mergeIntoMain = true
    automaticGenerationDuringBuild = false
}

// The plugin adds two profileable copies of release: benchmarkRelease (measured) and nonMinifiedRelease
// (generates). It leaves our own `benchmark` type alone (a name it treats as its own prefix), so the SOAK
// build is unchanged. Those two alone install as com.haithamassoli.naqi.perf, beside debug, release and
// `benchmark`, and they alone compile src/benchmarkSeed/ and set BENCHMARK_HOOKS. release has neither.
val profilingBuildTypes = listOf("benchmarkRelease", "nonMinifiedRelease")
android.sourceSets {
    profilingBuildTypes.forEach { maybeCreate(it).kotlin.directories.add("src/benchmarkSeed/java") }
}
androidComponents.onVariants { variant ->
    if (variant.buildType in profilingBuildTypes) {
        variant.applicationId.set("com.haithamassoli.naqi.perf")
        variant.sources.manifests.addStaticManifestFile("src/benchmarkSeed/AndroidManifest.xml")
        variant.buildConfigFields?.put(
            "BENCHMARK_HOOKS",
            com.android.build.api.variant.BuildConfigField("boolean", "true", "profiling variant"),
        )
    }
}

// The shared logic's tests live in core now; the documented gate (`testDebugUnitTest`) still runs them.
tasks.withType<Test>().configureEach { dependsOn(":core:test") }

// Coverage, advisory: only with -Pcoverage, so the gate's test run stays uninstrumented.
// `./gradlew -Pcoverage :app:koverHtmlReportDebug` (or koverXmlReportDebug) writes app/build/reports/kover/
// from the debug unit tests: :app's classes only, no thresholds. CI: .github/workflows/android-quality.yml.
// A bare -Pcoverage or -Pcoverage=true turns it on; -Pcoverage=false leaves it off.
// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
if (providers.gradleProperty("coverage").map { it.isEmpty() || it.toBoolean() }.getOrElse(false)) {
    apply(plugin = "org.jetbrains.kotlinx.kover")
}

dependencies {
    // org.json is part of the Android framework; bundling core's copy would only trip lint's
    // DuplicatePlatformClasses and never be loaded.
    implementation(project(":core")) { exclude(group = "org.json") }
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    // Installs the committed Baseline Profile on devices whose store does not (GitHub-release installs).
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    // M0 foundations
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.onnxruntime.android)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)
    implementation(libs.mlkit.face.detection)

    // M4: yt-dlp + a bundled ffmpeg. GPL-3.0 — linking these relicenses the app (see LICENSE).
    implementation(libs.youtubedl.android)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.youtubedl.aria2c)

    testImplementation(libs.junit)
    testImplementation(libs.json) // real org.json impl so Edl JSON round-trip tests run on the JVM
    testImplementation(libs.konsist) // package-boundary tests in src/test/.../architecture
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Leak detection in the debug build only. Never release, and never `benchmark`: that type is
    // initWith(release), so it does not see debugImplementation, and a heap dump mid-run would wreck a
    // timing. A debug build pauses for a few seconds when LeakCanary dumps the heap.
    debugImplementation(libs.leakcanary.android)
}
