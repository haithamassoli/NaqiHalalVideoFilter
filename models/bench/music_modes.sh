#!/usr/bin/env bash
# Music removal on the S23: Strong (htdemucs) and Fast (Spleeter), each with and without the YAMNet
# gate, on one source. Needs the benchmark build installed (./gradlew assembleBenchmark) and the source
# pushed to the device. Pulls each output to qa-assets/bench-out/music/<tag>/ with its log lines.
#
#   models/bench/music_modes.sh /sdcard/Movies/naqi-bench/vlog.webm vlog [configs...]
#   configs default to: strong-gate strong-nogate fast-gate fast-nogate
set -euo pipefail
SERIAL="${SERIAL:-R3CW5070LGM}"
PKG=com.haithamassoli.naqi.benchmark
SRC="$1"; NAME="$2"; shift 2
[ $# -gt 0 ] && CONFIGS=("$@") || CONFIGS=(strong-gate strong-nogate fast-gate fast-nogate)
OUT="$(cd "$(dirname "$0")/../.." && pwd)/qa-assets/bench-out/music"
A() { adb -s "$SERIAL" "$@"; }

cool() { # battery under 36 °C before each run, at most 10 min
  for _ in $(seq 120); do
    t=$(A shell dumpsys battery | awk '/^ *temperature:/{print $2; exit}')
    [ "${t:-0}" -le 360 ] && return; sleep 5
  done
}

for cfg in "${CONFIGS[@]}"; do
  case "$cfg" in
    strong-*) keep=vocals ;;
    fast-*) keep=vocals_fast ;;
  esac
  [[ "$cfg" == *-nogate ]] && gate=false || gate=true
  dir="$OUT/$NAME/$cfg"; mkdir -p "$dir"
  cool
  A shell am force-stop "$PKG"; sleep 1
  before=$(A shell 'ls /sdcard/Movies/Naqi/* /sdcard/Music/Naqi/* 2>/dev/null' | tr -d '\r' | sort)
  A logcat -c
  A shell am start -W -n "$PKG/com.haithamassoli.naqi.MainActivity" -e autorun_path "$SRC" \
    --ez remove_music true --es censor_who none --es keep_stems "$keep" --ez music_gate "$gate" --ez cloud false >/dev/null
  for _ in $(seq 720); do
    A logcat -d -s JobStats:I | grep -q 'SOAK total=' && break; sleep 5
  done
  A logcat -d -s JobStats:I AudioPipeline:I FilterWorker:E AndroidRuntime:E WM-WorkerWrapper:I > "$dir/log.txt"
  # This run's output only: a file that was not there before, from a job that succeeded.
  made=$(comm -13 <(echo "$before") <(A shell 'ls /sdcard/Movies/Naqi/* /sdcard/Music/Naqi/* 2>/dev/null' | tr -d '\r' | sort))
  if ! grep -q 'Worker result SUCCESS' "$dir/log.txt" || [ "$(echo "$made" | grep -c .)" -ne 1 ]; then
    echo "$cfg: FAILED (see $dir/log.txt)"; continue
  fi
  A pull "$made" "$dir/out.${made##*.}" >/dev/null
  echo "$cfg: $(grep -o 'SOAK total=[^ ]*' "$dir/log.txt") $(grep -oE '(music gate|fast): [^(]*' "$dir/log.txt" | head -1)"
done
