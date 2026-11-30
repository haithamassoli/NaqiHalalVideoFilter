# Music removal: Fast (Spleeter) vs Strong (htdemucs), YAMNet gate on every length

**Date:** 2026-11-30. **Android:** Galaxy S23 (SM-S911U1), `benchmark` build, cloud off, one run per
config, battery ≤ 36 °C at each start (USB-powered, so the gate is record-only). **Apple:** the same
code on a Mac (arm64, `naqiTests` Debug build, `BenchTests.musicModes`); no iPhone was attached, so
there is no iOS device number yet.

Harness: `models/bench/music_modes.sh` (S23 runs, pulls outputs) and `models/bench/music_quality.py`
(fixture and scores). Outputs land in `qa-assets/bench-out/music/` (gitignored).

## Sources

- **vlog**: `vlog45.webm`, the 4:29 speech-over-music vlog of `sep-t0.md` (AV1 + Opus). YAMNet hears
  music in 87.8 s of it.
- **fixture**: 140 s built by `music_quality.py mix` from three music-free vlog stretches and the
  CC BY / public-domain music of `sep-t0.md`: 0–30 speech · 30–60 + instrumental at −5 dB · 60–90 +
  instrumental at −20 dB (a quiet bed) · 90–100 sung alone · 100–130 speech + sung at −10 dB ·
  130–140 speech. AAC 256k `.m4a`, an audio-only job.

## Speed (S23, whole job)

| source | Strong, no gate | Strong, gate | Fast, no gate | Fast, gate |
|---|---|---|---|---|
| vlog 269 s | 271.9 s | 125.5 s (60/116 skipped) at 0.15 · 139.0 s (51/116) at 0.10 | 25.1 s | 24.4 s (3/23) |
| fixture 140 s | 134.0 s | 77.4 s (25/61) at 0.15 · 84.0 s (23/61) at 0.10 | 7.0 s | 7.1 s (1/12) |

Fast is 10–19× faster than ungated Strong. On the vlog its separate stage is 16.7 s, of which ORT is
~4.9 s for 20 windows (~245 ms per 11.9 s window); the rest is waiting on the AV1/Opus decode. The
gate barely moves Fast: a 12 s window rarely has no music in it or next to it on mixed content.

Mac (Debug, `naqiTests`), vlog audio: Fast 45× realtime ungated, 38× gated (2/23 skipped); Strong
15× ungated, 19× gated (49/116 skipped).

## Quality (fixture, S23 outputs)

Each cell: SI-SDR against the clean speech / dB of the music track left (least squares on speech +
music; 0 = untouched) / seconds YAMNet still calls music.

| output | 0–30 speech | 30–60 loud bed | 60–90 quiet bed | 90–100 sung alone | 100–130 sung bed | 130–140 speech |
|---|---|---|---|---|---|---|
| mix (input) | – | 6.4 / 0.0 / 26.3 | 19.9 / 0.0 / 0.0 | – / 0.0 / 7.8 | 9.7 / 0.0 / 5.8 | – |
| Strong, no gate | 21.5 | 15.3 / −22.3 / 0 | 20.2 / −13.4 / 0 | – / −0.1 / 6.8 | 11.0 / −3.4 / 0 | 22.9 |
| Strong, gate 0.10 | **27.0** | 15.3 / −22.3 / 0 | 19.7 / **−6.0** / 0 | – / −0.1 / 6.8 | 11.1 / −3.3 / 1.0 | **24.5** |
| Fast, no gate | 19.7 | 13.0 / −18.3 / 0 | 18.4 / −13.8 / 0 | – / −0.4 / 6.8 | 10.3 / −2.7 / 0 | 20.4 |
| Fast, gate 0.10 | 21.2 | 13.0 / −18.3 / 0 | 18.4 / −13.8 / 0 | – / −0.4 / 6.8 | 10.3 / −2.7 / 0 | 20.4 |

- **Strong removes more music than Fast**: −22.3 against −18.3 dB on a loud bed, and 1–2 dB better
  speech SI-SDR everywhere. Fast is the trade it says it is.
- **The gate improves speech-only stretches** (27.0 against 21.5 dB): they pass through untouched
  instead of being resynthesized.
- **Sung music stays in every mode**: to a vocal separator singing is a voice. Unchanged by this work.
- **The gate's cost is the quiet bed.** YAMNet scores a bed 20 dB under speech at 0.000–0.018, so the
  gate skips it, and Strong + gate takes 6 dB off it instead of 13. No threshold fixes that. Fast
  kept −13.8 dB here only because its 12 s windows touching the loud bed were separated anyway; an
  isolated quiet bed would pass through Fast too.

**Parity.** A plain numpy port of `apps/web/src/audio/dsp.ts` run on the fixture matches the S23's
Fast output at 28 dB SNR (the AAC floor) once aligned (the Android AAC priming, 2048 samples), and
the Mac's (`Spleeter.swift`, first minute of the vlog) at 34 dB, gain 1.001.

## The threshold: 0.15 → 0.10

At 0.15 the gated Strong output of the vlog kept ~1 s of music at 230 s that the ungated one removed
(YAMNet judge, frames ≥ 0.15 in one output and not the other). The two htdemucs chunks there
(228.8–233.8 s) score 0.130 and 0.111. At 0.10 both are separated and **no gated output, Fast or
Strong, holds a music frame the ungated one lacks**. The loudest non-music `MusicGate.kt` measured is
0.024, so 0.10 is still ~4× above it. Cost on the vlog: 51 instead of 56–60 chunks skipped.

## What is not measured

- No iPhone run: the iOS numbers are a Mac Debug test build.
- One run per config, except Strong + gate at 0.10 on the vlog: 163.3 s in a hot run, 139.0 s on the
  final build (both 51/116 skipped). Fast on the final build: 26.1 s. The spread is thermal.
- No listening pass. The judge (YAMNet) is the same model as the gate, so it is blind where the gate
  is; the fixture's music-track residual is the number that is not.
