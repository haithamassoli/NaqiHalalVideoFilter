package com.haithamassoli.naqi

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate builds debug only, so [BenchmarkPickTest] can't see release or `benchmark`. This reads
 * app/build.gradle.kts instead: BENCHMARK_HOOKS is false in defaultConfig, and only the two profiling
 * variants turn it on or add src/benchmarkSeed/. Widen that condition, or set the field in a build type,
 * and release would honour `bench_pick` and ship BenchmarkSeedReceiver.
 */
class BenchmarkHooksBuildTest {

    private val script: String = listOf("app/build.gradle.kts", "build.gradle.kts")
        .map(::File).first { it.isFile && it.readText().contains("profilingBuildTypes") }
        .readText()
        .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("""//[^\n]*"""), "")

    private val guard = "if (variant.buildType in profilingBuildTypes) {"

    /** The body of the `if` that turns the hooks on, braces matched. */
    private val guarded: IntRange by lazy {
        val start = script.indexOf(guard)
        assertTrue("onVariants no longer opens with `$guard`.", start >= 0)
        var depth = 0
        var i = start + guard.length - 1
        do {
            when (script[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        } while (depth > 0)
        start until i
    }

    @Test
    fun `only the two plugin profiling variants are profiling build types`() {
        val list = Regex("""val profilingBuildTypes = listOf\(([^)]*)\)""").find(script)
        assertTrue("profilingBuildTypes is gone or no longer a listOf.", list != null)
        assertEquals(
            setOf("benchmarkRelease", "nonMinifiedRelease"),
            Regex("\"([^\"]+)\"").findAll(list!!.groupValues[1]).map { it.groupValues[1] }.toSet(),
        )
    }

    @Test
    fun `the hooks are off by default and on only inside the profiling guard`() {
        val uses = Regex("BENCHMARK_HOOKS").findAll(script).map { it.range.first }.toList()
        val default = script.indexOf("""buildConfigField("boolean", "BENCHMARK_HOOKS", "false")""")
        assertTrue("defaultConfig must set BENCHMARK_HOOKS to false.", default >= 0)
        val elsewhere = uses.filterNot { it == default + "buildConfigField(\"boolean\", \"".length || it in guarded }
        assertEquals("BENCHMARK_HOOKS is set outside defaultConfig and the profiling guard.", emptyList<Int>(), elsewhere)
        assertTrue("The profiling guard no longer sets BENCHMARK_HOOKS.", uses.any { it in guarded })
    }

    @Test
    fun `the benchmark seed is added only for the profiling build types`() {
        val lines = script.lines()
        val offenders = Regex("benchmarkSeed").findAll(script).map { it.range.first }
            .filterNot { it in guarded }
            .map { pos -> lines[script.substring(0, pos).count { it == '\n' }].trim() }
            .filterNot { it.startsWith("profilingBuildTypes.forEach {") }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
