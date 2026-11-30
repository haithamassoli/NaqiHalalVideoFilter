package com.haithamassoli.naqi.ui.theme

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/*
 * Naqi's motion vocabulary. Reach for these before hand-building a fade/slide/expand combination,
 * and never use a default-spec fadeIn(), expandVertically() or animate*AsState: every spec comes
 * from MaterialTheme.motionScheme (the expressive scheme set in NaqiTheme).
 *
 * - Position and size use spatial specs (fast for small parts, default for cards, sections and
 *   pages); alpha and colour use effects specs, which never overshoot.
 * - Travel is short: a few dp for content, a third of the width for a page. Never a full slide.
 * - No scale-in on icons or content (Material reads scale as elevation): fade them.
 * - "Remove animations" (animator duration scale 0): Compose zeroes these durations itself, so
 *   content is simply there. Naqi's UI has no delay-based choreography to skip; if one is added,
 *   key it on ValueAnimator.areAnimatorsEnabled() re-read on resume, as PennyWise does.
 *
 * The animated splash screen keeps its own hand-tuned timing and does not use these.
 */

/** Short entrance travel for content appearing in place. */
private val EnterTravel = NaqiTokens.space5

/** Content appearing in place: an effects fade plus a short upward spatial slide. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiEnter(travel: Dp = EnterTravel): EnterTransition {
    val motion = MaterialTheme.motionScheme
    val px = with(LocalDensity.current) { travel.roundToPx() }
    return fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { px }
}

/** The reverse of [naqiEnter]: content leaving in place sinks the same short travel as it fades. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiExit(travel: Dp = EnterTravel): ExitTransition {
    val motion = MaterialTheme.motionScheme
    val px = with(LocalDensity.current) { travel.roundToPx() }
    return fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { px }
}

/** Plain fade in, for icons and small parts. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiFadeIn(): EnterTransition = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec())

/** Plain fade out, the pair of [naqiFadeIn]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiFadeOut(): ExitTransition = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())

/** A section opening under its heading: spatial size plus an effects fade. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiExpand(): EnterTransition {
    val motion = MaterialTheme.motionScheme
    return expandVertically(motion.defaultSpatialSpec(), expandFrom = Alignment.Top) +
        fadeIn(motion.defaultEffectsSpec())
}

/** A section closing back into its heading. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun naqiCollapse(): ExitTransition {
    val motion = MaterialTheme.motionScheme
    return shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Top) +
        fadeOut(motion.fastEffectsSpec())
}

/**
 * Where a page coming forward in a stepper starts, in px from its resting place: a third of the
 * width in from the reading direction's end, so it is negative (from the left) in right-to-left.
 */
fun stepTravelPx(fullWidth: Int, rtl: Boolean): Int = if (rtl) -fullWidth / 3 else fullWidth / 3

/**
 * A stepper changing page (onboarding). Forward slides the new page a third of the width in from
 * the reading direction's end while it fades in; backward only fades. The old page fades out
 * either way. Takes the scheme because AnimatedContent's transitionSpec isn't composable: read
 * `MaterialTheme.motionScheme` in composition and pass it in.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun naqiStep(motion: MotionScheme, forward: Boolean, rtl: Boolean): ContentTransform {
    val enter = if (forward) {
        slideInHorizontally(motion.defaultSpatialSpec()) { stepTravelPx(it, rtl) } + fadeIn(motion.defaultEffectsSpec())
    } else {
        fadeIn(motion.defaultEffectsSpec())
    }
    return enter togetherWith fadeOut(motion.fastEffectsSpec())
}
