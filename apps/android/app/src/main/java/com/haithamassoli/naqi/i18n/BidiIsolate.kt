// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
package com.haithamassoli.naqi.i18n

/** FIRST STRONG ISOLATE and POP DIRECTIONAL ISOLATE (Unicode bidi, UAX #9). */
private const val FSI = '⁨'
private const val PDI = '⁩'

/**
 * [name] — a video title, a file name, anything Naqi did not write itself — in a first-strong isolate,
 * for dropping into a localized sentence or a notification line.
 *
 * A line takes its direction from its first strong letter. "video.mp4" at the head of an Arabic line
 * laid the whole line out left to right, and an Arabic title at the head of "%1$s will be removed…"
 * turned the English sentence right to left. Inside the isolate the name keeps its own direction, and
 * the line skips it when picking one, so it takes the sentence's — or, for a name alone on a line, the
 * UI's. Digits and brackets at the name's edges stay with the name instead of hopping across it.
 *
 * Unlike PennyWise, which only isolates in right-to-left languages, this isolates in both: Naqi's users
 * keep Arabic titles on English phones as often as Latin ones on Arabic phones. Isolates are invisible
 * and TalkBack skips them.
 */
fun bidiIsolate(name: String): String = if (name.isEmpty()) name else "$FSI$name$PDI"
