# Performance: Baseline Profile, Macrobenchmark and APK size

Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

This is about the app's own startup and screens, not filtering speed. Filtering is timed with the
`benchmark` build type and its SOAK log lines (`app/build.gradle.kts`, `video-performance-plan-v2.md`),
which this does not change.

`:baselineprofile` holds a Baseline Profile generator and Macrobenchmarks for two journeys:

- **startup**: a cold start to the pick screen.
- **navigation**: pick → options → back → activity (the jobs screen) → back.

No journey starts a filter job: the options journey looks at Start and never presses it.

Nothing here runs during a normal build. `assembleDebug`, `assembleRelease` and the gate
(`compileDebugKotlin testDebugUnitTest`) never compile the test module's code or touch a device.

**A profile is committed** in `app/src/main/generated/baselineProfiles/` (`baseline-prof.txt`,
`startup-prof.txt`). AGP compiles it into every release APK as `assets/dexopt/baseline.prof`, and
`androidx.profileinstaller` installs it on first launch, since a GitHub-release install has no store to
do that. The build also hands `startup-prof.txt` to D8 when it merges the dex, to put startup code
first.

## Variants and the seed

The `androidx.baselineprofile` plugin adds two profileable copies of `release`, both installed as
`com.haithamassoli.naqi.perf`, beside debug, release and `benchmark`:

- `nonMinifiedRelease` generates the profile.
- `benchmarkRelease` is what gets measured.

It leaves Naqi's own `benchmark` build type alone. Only those two variants:

- compile `app/src/benchmarkSeed/`, a receiver that marks the tour done and "What's new" seen, and
  marks the app and yt-dlp update checks as just done, so no network call lands in a timing. It
  changes no filter setting. It is guarded by the `DUMP` permission, which adb holds and an installed
  app cannot get; the tests call it with `am broadcast`.
- set `BuildConfig.BENCHMARK_HOOKS`, which lets `--es bench_pick file:///…` start the app with that
  source already picked (`BenchmarkPick.kt`). That is how the journeys reach the options screen
  without driving the system file picker. The path does not exist; the options screen's probe fails
  quietly and still shows every control.

`release` has neither the seed nor the hook, and a unit test checks that debug has no hook either.

## Requirements

- An API 34+ device or emulator. Below 34, resetting compilation reinstalls the app, which wipes the
  seed.
- The device language set to English: the journeys find buttons by their English labels.
- `ANDROID_SERIAL` set; connected tasks otherwise run on every attached device.
- Nothing else holding UiAutomation (agent-device's snapshot helper does). Android allows one, and the
  tests fail with `UiAutomationService ... already registered`.
- The models (`scripts/fetch-models.sh`), as for any build.

## Regenerate the profile

```sh
ANDROID_SERIAL=<serial> ./gradlew :app:generateBaselineProfile
```

It merges the result into `app/src/main/generated/baselineProfiles/`. Regenerate when the pick,
options or activity screen or the startup path changes substantially, or after a Compose, Kotlin or AGP
upgrade, and re-measure before committing. A physical device gives the better profile; the committed
one is from an emulator (see below).

## Run the benchmarks

```sh
ANDROID_SERIAL=<serial> ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
```

On an emulator add both of these, or Macrobenchmark refuses to run:

```sh
-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.skipBenchmarksOnEmulator=false
```

Results land in `baselineprofile/build/outputs/connected_android_test_additional_output/`.

`startupProfile` and `navigationProfile` use `CompilationMode.Partial(Require)`: every rule in the
APK's `baseline.prof`, the libraries' and ours. The `*WarmupOnly` tests install none and run three
warm-up iterations first, which shows what a JIT-only install reaches after use. To isolate our own
profile, build `benchmarkRelease` with and without `app/src/main/generated/`, run the `*Profile` tests
on each, and alternate the APKs across rounds so drift favours neither.

## Performance report

`scripts/perf-report.sh` runs `startupProfile` and `navigationProfile` on one device, builds the
release APK, and prints a Markdown report: time to initial display, frame CPU time and overrun
(P50/P90/P99), memory (`MemoryUsageMetric`), and the APK's size, its compressed dex, and
`assets/models/` (the ONNX models, most of the APK). On an emulator it adds the two flags above itself.

```sh
ANDROID_SERIAL=<serial> scripts/perf-report.sh          # report only
ANDROID_SERIAL=<serial> scripts/perf-report.sh --gate   # also fail on docs/perf-thresholds.json
```

The gate reads thresholds by device model (`Build.MODEL`), so it only applies to a device it was
calibrated on; a model the file does not list is reported and never gated. It lists none yet, and
should never list an emulator. To add a phone, run the report on it a few times and set each limit
above the slowest run.

CI ([`android-perf-report.yml`](../../../.github/workflows/android-perf-report.yml)) is report only,
weekly and on demand (Actions → Android performance report → Run workflow): it builds the unsigned
release APK and writes its size and the size of `assets/models/` to the job summary. It runs no
benchmarks: timings need a device.

## Last measurement

**Emulator numbers, not a phone's.** 30 November 2026, `scripts/perf-report.sh --gate` once on an
API 36 (Android 16) arm64 emulator with 16 KB pages (`sdk_gphone16k_arm64`) on an Apple M3 laptop that
was busy with other builds, against `benchmarkRelease` with the committed profile, 10 iterations each.
Medians unless a percentile is named. An emulator renders and schedules unlike any phone, so use these
only to compare later runs on the same emulator. No threshold is set from them.

| | Value |
|---|---|
| Cold start to the pick screen, time to initial display (ms) | 1,084 (988 to 1,510) |
| Java heap / anonymous RSS once the pick screen settles (MB) | 5.1 / 51.5 |
| Navigation frame CPU time P50 / P90 / P99 (ms) | 63.8 / 140.1 / 283.1 |
| Navigation frame overrun P50 / P90 / P99 (ms) | 75.8 / 184.7 / 361.9 |
| Peak Java heap / anonymous RSS during navigation (MB) | 8.4 / 58.2 |
| Release APK (MB) | 252.9 |
| of which compressed dex / `assets/models/` (6 models) (MB) | 37.7 / 137.7 |

The frame times say more about the emulator's rendering than about the app. Merging the dex of `release` or `benchmarkRelease` prints "Startup
method not found" for some of `PickOpsScreen`'s synthetic lambdas: those startup-profile rules match
no method in that build's dex and are skipped. It is a warning, not a failure.

What it does not show yet is the profile's gain: that needs a phone, `startupProfile` against
`startupWarmupOnly`, and the two-APK comparison above.
