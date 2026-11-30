#!/usr/bin/env python3
"""Performance report for apps/android: Macrobenchmark results and APK sizes as Markdown.

Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

Usage:
  scripts/perf_report.py [--results DIR] [--apk PATH ...] [--gate THRESHOLDS.json]

--results  Directory searched for *benchmarkData.json (Macrobenchmark output).
--apk      APK files to size (repeatable): the whole file, its compressed dex, and assets/models/,
           the ONNX models that make up most of it.
--gate     Fail (exit 1) when a metric exceeds its threshold for the measured device. Thresholds
           are keyed by device model (Build.MODEL), so a model with no entry, an emulator included,
           is reported and never gated. Without --gate the report never fails.

Stdlib only, so it runs on a bare CI runner. See docs/performance.md.
"""
import argparse
import glob
import json
import os
import sys
import zipfile

MODELS_PREFIX = "assets/models/"


def load_benchmarks(results_dir):
    """Rows of (benchmark, metric, stat, value, min, max), and the device model they ran on."""
    rows, device = [], None
    pattern = os.path.join(results_dir, "**", "*benchmarkData.json")
    for path in sorted(glob.glob(pattern, recursive=True)):
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        build = data.get("context", {}).get("build", {})
        device = device or build.get("model")
        for bench in data.get("benchmarks", []):
            name = bench["name"]
            for metric, v in bench.get("metrics", {}).items():
                rows.append((name, metric, "median", v["median"], v.get("minimum"), v.get("maximum")))
            for metric, v in bench.get("sampledMetrics", {}).items():
                for p in ("P50", "P90", "P99"):
                    if p in v:
                        rows.append((name, metric, p, v[p], None, None))
    return rows, device


def apk_sizes(paths):
    """(name, file size, compressed dex, compressed models, model count) per APK, in bytes."""
    out = []
    for p in paths:
        with zipfile.ZipFile(p) as z:
            entries = z.infolist()
        dex = sum(i.compress_size for i in entries if i.filename.endswith(".dex"))
        models = [i for i in entries if i.filename.startswith(MODELS_PREFIX) and not i.is_dir()]
        out.append((os.path.basename(p), os.path.getsize(p), dex, sum(i.compress_size for i in models), len(models)))
    return out


def gate(rows, device, thresholds):
    """Failures for every threshold the device has and the results exceed (or lack)."""
    limits = {k: v for k, v in thresholds.get(device or "", {}).items() if not k.startswith("_")}
    values = {f"{n}.{m}.{s}": v for n, m, s, v, _, _ in rows}
    failures = []
    for key, limit in limits.items():
        v = values.get(key)
        if v is None:
            failures.append(f"{key}: not measured")
        elif v > limit:
            failures.append(f"{key}: {fmt(v)} > {fmt(limit)}")
    return limits, failures


def fmt(v):
    return f"{v:,.1f}" if isinstance(v, float) and not v.is_integer() else f"{v:,.0f}"


def mb(n):
    return f"{n / (1024 * 1024):,.1f}"


def report(results_dir, apks, thresholds_path):
    """The Markdown lines and the failures; no failures unless thresholds_path is given."""
    lines, failures = ["## Android performance report", ""], []
    rows, device = load_benchmarks(results_dir) if results_dir else ([], None)

    if rows:
        lines += [f"Device: **{device}**", "",
                  "| Benchmark | Metric | Stat | Value | Min | Max |", "|---|---|---|---:|---:|---:|"]
        for name, metric, stat, v, lo, hi in rows:
            lo_s = fmt(lo) if lo is not None else ""
            hi_s = fmt(hi) if hi is not None else ""
            lines.append(f"| {name} | {metric} | {stat} | {fmt(v)} | {lo_s} | {hi_s} |")
        lines.append("")
    elif results_dir:
        lines += ["No benchmark results found.", ""]

    if apks:
        lines += ["| APK | Size (MB) | Compressed dex (MB) | assets/models (MB) | Models |",
                  "|---|---:|---:|---:|---:|"]
        for name, size, dex, models, count in apk_sizes(apks):
            lines.append(f"| {name} | {mb(size)} | {mb(dex)} | {mb(models)} | {count} |")
        lines.append("")

    if thresholds_path and not rows:
        # Missing or empty results must not pass as "nothing regressed".
        failures.append("no benchmark results to gate on")
    elif thresholds_path:
        with open(thresholds_path, encoding="utf-8") as f:
            limits, failures = gate(rows, device, json.load(f))
        if not limits:
            lines.append(f"Gate: no thresholds for `{device}`, so nothing was gated.")
        elif not failures:
            lines.append(f"Gate passed ({len(limits)} thresholds).")
    lines += [f"Gate failed: {f}" for f in failures]
    return lines, failures


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--results")
    ap.add_argument("--apk", action="append", default=[])
    ap.add_argument("--gate")
    args = ap.parse_args()
    lines, failures = report(args.results, args.apk, args.gate)
    print("\n".join(lines))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
