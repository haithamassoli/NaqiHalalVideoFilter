package com.haithamassoli.naqi.architecture

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.Assert.assertTrue

/**
 * The app's production sources (main and every build type), read by Konsist for the package-boundary
 * tests in this directory. Only `import` lines are checked, so a fully qualified name in code would get
 * past a rule: don't use one to get around it, move the code instead.
 */
internal object AppSources {
    const val APP = "com.haithamassoli.naqi"

    /**
     * Konsist names a module after the directory above `src`, so `app` also matches apps/windows/app
     * when it takes the monorepo root as the project root. Keep only this app's files.
     */
    val files: List<KoFileDeclaration> by lazy {
        Konsist.scopeFromProduction(moduleName = "app").files
            .filter { it.path.replace('\\', '/').contains(ANDROID_APP_SRC) }
            .also { check(it.isNotEmpty()) { "Konsist found no sources under $ANDROID_APP_SRC" } }
    }

    private const val ANDROID_APP_SRC = "/apps/android/app/src/"

    /** Files in [pkg] or below it. Asserts there are some, so a renamed package can't empty a rule. */
    fun inPackages(vararg pkg: String): List<KoFileDeclaration> {
        pkg.forEach { p ->
            assertTrue(
                "No source file is in $p any more. Did the package move? Point the rule at it.",
                files.any { it.isInPackage(p) },
            )
        }
        return files.filter { file -> pkg.any { file.isInPackage(it) } }
    }

    /**
     * One line per import in [subjects] that falls within any of [forbidden], as
     * `path: import name`. Empty when the boundary holds.
     */
    fun violations(subjects: List<KoFileDeclaration>, forbidden: List<String>): List<String> =
        subjects.flatMap { file ->
            file.imports
                .map { if (it.isWildcard) "${it.name}.*" else it.name }
                .filter { import -> forbidden.any { import.removeSuffix(".*").isWithin(it) } }
                .map { "${file.repoPath}: import $it" }
        }

    fun assertNone(message: String, violations: List<String>) =
        assertTrue(message + "\n" + violations.joinToString("\n") { "  $it" }, violations.isEmpty())

    /** `a.b` contains `a.b` itself and everything under `a.b.`, but not `a.bc`. */
    fun String.isWithin(prefix: String) = this == prefix || startsWith("$prefix.")

    fun KoFileDeclaration.isInPackage(pkg: String) = packagee?.name?.isWithin(pkg) == true

    private val KoFileDeclaration.repoPath: String
        get() = "app/src/" + path.replace('\\', '/').substringAfter(ANDROID_APP_SRC)
}
