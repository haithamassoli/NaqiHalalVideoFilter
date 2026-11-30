package com.haithamassoli.naqi

/**
 * How the Baseline Profile journeys reach the options screen, which needs a picked video, without
 * driving the system file picker (docs/performance.md). `--es bench_pick file:///…` on launch starts the
 * app with that source already picked. Read only when [BuildConfig.BENCHMARK_HOOKS] is on, which is the
 * two profiling variants alone: in release and every other build the extra is ignored.
 *
 * The journeys never press Start, so no job runs; the path need not even exist, since the options
 * screen's probe fails quietly and still shows every option.
 */
internal object BenchmarkPick {
    const val EXTRA = "bench_pick"

    /** The source to start on, or null: always null with [hooks] off, and only ever a `file:///` path. */
    fun source(hooks: Boolean, extra: String?): String? =
        extra?.takeIf { hooks && it.startsWith("file:///") }
}
