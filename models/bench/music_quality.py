#!/usr/bin/env python3
"""Fast vs Strong music removal, gate on and off: quality on a known-answer mix.

  .venv-bench/bin/python models/bench/music_quality.py mix <vlog.webm> <music-dir> <out-dir>
  .venv-bench/bin/python models/bench/music_quality.py score <out-dir> <output>... > score.json
  .venv-bench/bin/python models/bench/music_quality.py table score.json   # markdown

`mix` builds `mix.m4a` plus the clean `speech.wav` / `music.wav` it was made from: speech is three
music-free stretches of the vlog (YAMNet music < 0.02, docs/bench/sep-t0.md), music is the CC BY /
public-domain clips listed in docs/bench/sep-t0.md. Segments (seconds):

  0-30 speech · 30-60 + instrumental at -5 dB · 60-90 + instrumental at -20 dB (a quiet bed)
  90-100 sung music alone · 100-130 speech + sung at -10 dB · 130-140 speech

`score` prints, per segment, SI-SDR of each output against the clean speech, how many dB of the
music track are left in it (0 = untouched), and the seconds YAMNet still calls music (the judge the gate itself uses, so it is blind where the gate is). Outputs are
whatever the app wrote (.m4a/.mp4); they are aligned to the mix by cross-correlation.
"""
import json
import subprocess
import sys
from pathlib import Path

import numpy as np
import soundfile as sf

sys.path.insert(0, str(Path(__file__).parent))
import score_sep  # noqa: E402  (the YAMNet judge)

SR = 44_100
SPEECH = [(253.5, 263.5), (110.175, 120.175), (123.825, 133.825)]
# (name, file, start s, segment, level of the music against the speech in dB; None = music alone)
SEGMENTS = [
    ("speech", None, 0, (0, 30), None),
    ("loud bed", "carefree.mp3", 20, (30, 60), -5),
    ("quiet bed", "night_owl.mp3", 30, (60, 90), -20),
    ("sung alone", "auld.ogg", 20, (90, 100), None),
    ("sung bed", "battle.ogg", 10, (100, 130), -10),
    ("speech", None, 0, (130, 140), None),
]


def decode(path, start=0.0, dur=None, ch=2):
    cmd = ["ffmpeg", "-v", "error", "-ss", f"{start}", "-i", str(path)]
    if dur:
        cmd += ["-t", f"{dur}"]
    cmd += ["-f", "f32le", "-ac", str(ch), "-ar", str(SR), "-"]
    x = np.frombuffer(subprocess.check_output(cmd), np.float32)
    return x.reshape(-1, ch).T.copy()


def rms(x):
    return float(np.sqrt(np.mean(x ** 2)) + 1e-12)


def mix(vlog, music_dir, out):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    speech_clips = [decode(vlog, a, b - a) for a, b in SPEECH]
    total = SEGMENTS[-1][3][1] * SR
    speech = np.zeros((2, total), np.float32)
    music = np.zeros((2, total), np.float32)
    k = 0
    for name, file, start, (a, b), level in SEGMENTS:
        n = (b - a) * SR
        if level is not None or file is None:
            s = np.concatenate([speech_clips[(k + i) % 3] for i in range(4)], axis=1)[:, :n]
            k += 1
            speech[:, a * SR:b * SR] = s
        if file:
            m = decode(Path(music_dir) / file, start, b - a)[:, :n]
            ref = rms(speech_clips[0]) if level is None else rms(speech[:, a * SR:b * SR])
            gain = ref * 10 ** ((level or 0) / 20) / rms(m)
            music[:, a * SR:a * SR + m.shape[1]] = m * gain
    m = speech + music
    peak = np.abs(m).max()
    if peak > 0.98:
        speech, music, m = (x * 0.98 / peak for x in (speech, music, m))
    sf.write(out / "speech.wav", speech.T, SR, subtype="FLOAT")
    sf.write(out / "music.wav", music.T, SR, subtype="FLOAT")
    sf.write(out / "mix.wav", m.T, SR, subtype="FLOAT")
    subprocess.check_call(["ffmpeg", "-v", "error", "-y", "-i", out / "mix.wav", "-c:a", "aac", "-b:a", "256k",
                           out / "mix.m4a"])
    print(f"wrote {out}/mix.m4a ({total / SR:.0f} s)")


def align(ref, x):
    """Shift x (mono) onto ref by the cross-correlation peak within ±0.2 s."""
    n = 1 << int(np.ceil(np.log2(len(ref) + len(x))))
    c = np.fft.irfft(np.fft.rfft(ref, n) * np.conj(np.fft.rfft(x, n)), n)
    lim = int(0.2 * SR)
    lag = int(np.argmax(np.concatenate([c[:lim], c[-lim:]])))
    lag = lag if lag < lim else lag - 2 * lim
    y = np.roll(x, lag) if lag >= 0 else np.roll(x, lag)
    return y[:len(ref)] if len(y) >= len(ref) else np.pad(y, (0, len(ref) - len(y))), lag


def si_sdr(est, ref):
    a = np.dot(est, ref) / (np.dot(ref, ref) + 1e-12)
    t = a * ref
    return 10 * np.log10(np.sum(t ** 2) / (np.sum((est - t) ** 2) + 1e-12))


def music_left(est, speech, music):
    """dB of the music track still in est: least squares est ≈ a·speech + b·music, 20·log10(b)."""
    if np.dot(music, music) < 1e-9:
        return None
    (a, b), *_ = np.linalg.lstsq(np.stack([speech, music], 1), est, rcond=None)
    return round(float(20 * np.log10(abs(b) + 1e-6)), 1)


def score(out_dir, outputs):
    out_dir = Path(out_dir)
    speech = sf.read(out_dir / "speech.wav", dtype="float32")[0].mean(axis=1)
    music = sf.read(out_dir / "music.wav", dtype="float32")[0].mean(axis=1)
    mixed = sf.read(out_dir / "mix.wav", dtype="float32")[0].mean(axis=1)
    yam = score_sep.Yamnet()
    rows = {}
    for path in [str(out_dir / "mix.wav")] + outputs:
        x = decode(path).mean(axis=0) if not path.endswith("mix.wav") else mixed  # ffmpeg -ac 1 adds √2
        x, lag = align(mixed, x)
        row = {"lag_ms": round(1000 * lag / SR, 1)}
        for name, _, _, (a, b), level in SEGMENTS:
            seg = slice(a * SR, b * SR)
            key = f"{a}-{b} {name}"
            sdr = None if level is None and name != "speech" else round(float(si_sdr(x[seg], speech[seg])), 1)
            music_s = yam.residual_music_seconds(np.stack([x[seg], x[seg]]), SR)["seconds"]
            row[key] = {"si_sdr": sdr, "music_s": round(music_s, 1),
                        "music_db": music_left(x[seg], speech[seg], music[seg])}
        rows[Path(path).parent.name + "/" + Path(path).name] = row
    print(json.dumps(rows, indent=1))
    return rows



def table(score_json):
    d = json.loads(Path(score_json).read_text())
    keys = [k for k in next(iter(d.values())) if k != "lag_ms"]
    print("| output | " + " | ".join(keys) + " |")
    print("|---" * (len(keys) + 1) + "|")
    for name, row in d.items():
        cells = []
        for k in keys:
            c = row[k]
            sdr = f"{c['si_sdr']} dB" if c["si_sdr"] is not None else "–"
            mus = f"{c['music_db']} dB" if c["music_db"] is not None else "–"
            cells.append(f"{sdr} / {mus} / {c['music_s']} s")
        print(f"| {name} | " + " | ".join(cells) + " |")


if __name__ == "__main__":
    if sys.argv[1] == "mix":
        mix(*sys.argv[2:5])
    elif sys.argv[1] == "table":
        table(sys.argv[2])
    else:
        score(sys.argv[2], sys.argv[3:])

