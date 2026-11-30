package com.haithamassoli.naqi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BenchmarkPickTest {

    @Test
    fun `with hooks off the extra is ignored`() {
        assertNull(BenchmarkPick.source(hooks = false, extra = "file:///data/local/tmp/clip.mp4"))
    }

    @Test
    fun `with hooks on a file path is the source`() {
        assertEquals(
            "file:///data/local/tmp/clip.mp4",
            BenchmarkPick.source(hooks = true, extra = "file:///data/local/tmp/clip.mp4"),
        )
    }

    @Test
    fun `with hooks on anything but a file path is ignored`() {
        assertNull(BenchmarkPick.source(hooks = true, extra = null))
        assertNull(BenchmarkPick.source(hooks = true, extra = "content://media/external/video/1"))
        assertNull(BenchmarkPick.source(hooks = true, extra = "https://example.com/v.mp4"))
        assertNull(BenchmarkPick.source(hooks = true, extra = ""))
    }

    /** The unit tests build debug, which must never carry the profiling hook (only benchmarkRelease does). */
    @Test
    fun `the debug build has no benchmark hooks`() {
        assertFalse(BuildConfig.BENCHMARK_HOOKS)
    }
}
