// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
package com.haithamassoli.naqi.update

import android.content.Context
import com.haithamassoli.naqi.R

/**
 * The "What's new" dialog shown once after the app updates.
 *
 * The notes ship in the APK: `res/raw/whats_new.txt` and its Arabic twin `res/raw-ar/whats_new.txt`,
 * written for the release they ship in (docs/RELEASING.md). Bullets only, one per line:
 *
 * ```
 * • Feature one
 * - Feature two
 * ```
 *
 * `•`, `-` and `*` all start a bullet. A non-blank line without one continues the bullet above it, so a
 * long bullet can wrap; before the first bullet it is a title and is dropped, since the dialog builds
 * its own title from the version.
 */
object WhatsNew {

    enum class Action {
        /** Show the dialog; mark the version seen when it is dismissed. */
        SHOW,

        /** Nothing to show for this version, ever: record it so the next update is the one that shows. */
        MARK_SEEN,

        /** Already handled for this version. */
        NONE,
    }

    private val BULLET = Regex("""^[•\-*]\s*""")

    fun parse(content: String): List<String> {
        val items = mutableListOf<String>()
        content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val bullet = BULLET.find(line)
            when {
                bullet != null -> items += line.substring(bullet.range.last + 1).trim()
                items.isNotEmpty() -> items[items.lastIndex] = "${items.last()} $line"
                // A title line before the first bullet.
                else -> Unit
            }
        }
        return items.filter { it.isNotEmpty() }
    }

    /**
     * Whether this launch shows the notes for [currentCode].
     *
     * Only after an update: a fresh install has nothing "new" to the user, so while the first-launch
     * tour is unfinished ([onboarded] false) the version is marked seen and the dialog never sits over
     * the tour. A [seenCode] of null on an onboarded install means it was updated from a build that
     * predates the dialog, which is an update like any other. A downgrade ([seenCode] above
     * [currentCode]) shows nothing.
     */
    fun decide(currentCode: Int, seenCode: Int?, onboarded: Boolean, hasNotes: Boolean): Action = when {
        seenCode != null && seenCode >= currentCode -> Action.NONE
        !onboarded || !hasNotes -> Action.MARK_SEEN
        else -> Action.SHOW
    }

    /** The bundled notes in the context's language; empty if the file is missing or unreadable. */
    fun read(context: Context): List<String> = runCatching {
        context.resources.openRawResource(R.raw.whats_new).bufferedReader().use { parse(it.readText()) }
    }.getOrDefault(emptyList())
}
