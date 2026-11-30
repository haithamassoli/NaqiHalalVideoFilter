#!/usr/bin/env bash
#
# Device performance report for apps/android: cold start to the pick screen, the pick → options →
# activity navigation, memory, and the release APK's size. Runs the Macrobenchmarks on one connected
# device, then prints a Markdown report. See docs/performance.md.
# Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
#
# Usage, from apps/android:
#   ANDROID_SERIAL=<serial> scripts/perf-report.sh           # report only, never fails on numbers
#   ANDROID_SERIAL=<serial> scripts/perf-report.sh --gate    # also fail on docs/perf-thresholds.json
#
# The gate only checks device models listed in the thresholds file; any other model, an emulator
# included, is reported and never gated. Needs the models (scripts/fetch-models.sh) like any build.

set -euo pipefail
cd "$(dirname "$0")/.."

: "${ANDROID_SERIAL:?set ANDROID_SERIAL to the device to measure (adb devices)}"
export ANDROID_SERIAL

results=baselineprofile/build/outputs/connected_android_test_additional_output
rm -rf "$results"

# The profile-installed tests only; the *WarmupOnly ones answer a different question (what a
# JIT-only install reaches) and double the run time.
pkg=com.haithamassoli.naqi.baselineprofile.PerformanceBenchmarks
args=(-Pandroid.testInstrumentationRunnerArguments.class="$pkg#startupProfile,$pkg#navigationProfile")

# Macrobenchmark refuses to time an emulator unless told to; its numbers are still worth a trend.
if [[ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" == 1 || "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]; then
  echo "Emulator: the numbers are for comparing runs on this emulator only." >&2
  args+=(-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR)
  args+=(-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.skipBenchmarksOnEmulator=false)
fi

./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest :app:assembleRelease "${args[@]}"

gate=()
[[ "${1:-}" == "--gate" ]] && gate=(--gate docs/perf-thresholds.json)

apks=()
for apk in app/build/outputs/apk/release/*.apk; do
  [[ -f "$apk" ]] && apks+=(--apk "$apk")
done

# The ${a[@]+...} form: macOS bash 3.2 calls an empty array unbound under set -u.
python3 scripts/perf_report.py --results "$results" ${apks[@]+"${apks[@]}"} ${gate[@]+"${gate[@]}"}
