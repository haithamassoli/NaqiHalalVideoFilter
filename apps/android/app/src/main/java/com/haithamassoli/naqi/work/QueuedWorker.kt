package com.haithamassoli.naqi.work

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.i18n.inAppLanguage
import com.haithamassoli.naqi.model.FilterOps
import kotlinx.coroutines.CancellationException

/**
 * What [FilterWorker] and [com.haithamassoli.naqi.download.DownloadWorker] share: the link back to the
 * queue item that spawned them, and the failure rule that link forces.
 *
 * **A queue-driven run never returns failure.** WorkManager fails every request chained behind a failed
 * one, so a single unfilterable item or dead link would take the rest of the queue with it. The real
 * outcome is recorded in `queue.json`, where the UI reads it; the chain only ever learns that this
 * request finished. The picker/debug path (no [FilterWorker.KEY_QUEUE_ID]) keeps real failures — that is
 * what `JobsScreen` reads, and nothing is chained behind it to kill.
 *
 * This lived twice, once per worker, with the invariant restated in both. Two copies of a rule that must
 * hold in both places is one edit away from holding in neither.
 */
// Public, not internal: WorkManager instantiates the two subclasses reflectively, so they must stay
// public — and a public class may not expose an internal supertype. The members below carry the
// module scoping instead, which is what actually matters (Queue.Item is internal too).
abstract class QueuedWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    /** Non-null when this run came from the share queue rather than the picker or the debug intent. */
    internal val queueId: String? = inputData.getString(FilterWorker.KEY_QUEUE_ID)

    /**
     * The context to resolve anything the user reads from: stage lines (shown in the jobs screen too),
     * download stats. In the app's language, not necessarily the device's — see [inAppLanguage]. A
     * getter, so a language changed mid-job reaches the next progress tick.
     */
    internal val appLanguage: Context get() = applicationContext.inAppLanguage()

    /** The worker's body. Implement this, not [doWork]. */
    internal abstract suspend fun work(): Result

    /**
     * Enforces the rule above for failures nobody caught — `setForeground` throwing on API 31+ when a
     * chained item starts while the app is in the background, a crash between two stages. Escaping
     * doWork marked the request FAILED, WorkManager cascaded that to every item chained behind it, and
     * `queue.json` kept all of them in DOWNLOADING/PENDING forever: the "stuck in the queue" bug.
     */
    final override suspend fun doWork(): Result = try {
        work()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Log.e("QueuedWorker", "uncaught failure in ${javaClass.simpleName}", t)
        fail(R.string.err_generic)
    }

    /**
     * `setForeground` that degrades instead of throwing. On API 31+ a chained item that starts while
     * the app is in the background is refused an FGS (unless the user exempted Naqi from battery
     * optimization) — the second item of every queue drained with the screen off. Running as a plain
     * job is slower and the system may stop it, but a stopped worker is re-run and resumes; a thrown
     * one failed the item for nothing.
     */
    internal suspend fun tryForeground(info: ForegroundInfo) {
        try {
            setForeground(info)
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException is one
            Log.w("QueuedWorker", "foreground refused; continuing as a background job", e)
        }
    }

    internal fun queued(transform: (Queue.Item) -> Queue.Item) {
        queueId?.let { Queue.update(applicationContext, it, transform) }
    }

    /**
     * A finished item leaves the queue: its output is in the library now, and a DONE row only listed
     * the same file twice. Failures stay — Retry is the one thing still worth doing to them.
     */
    internal fun finished() {
        queueId?.let { Queue.remove(applicationContext, it) }
    }

    /**
     * Record [message] against the queue item and end the run — success for a queued run (see above),
     * a real failure otherwise. [resumable] tells the UI completed segments are still on disk.
     */
    internal fun fail(@StringRes message: Int, resumable: Boolean = false): Result {
        queued { it.copy(state = Queue.State.FAILED, error = message) }
        val data = workDataOf(
            FilterWorker.KEY_OUTPUT_MESSAGE to message,
            FilterWorker.KEY_RESUMABLE to resumable,
        )
        return if (queueId != null) Result.success(data) else Result.failure(data)
    }
}

/**
 * The [FilterOps] wire format, in one place.
 *
 * These fields were spelled out three times — twice being written in [JobController] and once
 * being read back in `DownloadWorker` — so adding an option reached whichever copies you remembered.
 * The read and the write now cannot disagree.
 */
internal fun FilterOps.pairs(): Array<Pair<String, Any?>> = arrayOf(
    FilterWorker.KEY_REMOVE_MUSIC to removeMusic,
    // Only the new key is written; the legacy boolean is read-side back-compat and nothing else.
    // Emitting both would leave two sources of truth for one option, one of which cannot say "women".
    FilterWorker.KEY_CENSOR_WHO to censorWho,
    FilterWorker.KEY_WHOLE_FRAME to wholeFrameBlur,
    FilterWorker.KEY_BODY_BLUR to bodyBlur,
    FilterWorker.KEY_BODY_PRECISE to bodyPrecise,
    FilterWorker.KEY_CENSOR_NSFW to censorNsfw,
    FilterWorker.KEY_STRICTNESS to strictness,
    FilterWorker.KEY_BLUR_AMOUNT to blurAmount,
    FilterWorker.KEY_GRAYSCALE to grayscale,
    FilterWorker.KEY_SOLID_COLOR to solidColor,
    FilterWorker.KEY_KEEP_STEMS to keepStems,
)

/** Inverse of [pairs]; the defaults are the ones [FilterOps] itself declares. */
internal fun Data.filterOps(): FilterOps = FilterOps(
    removeMusic = getBoolean(FilterWorker.KEY_REMOVE_MUSIC, false),
    // A job enqueued before the rename is still sitting in WorkManager's database carrying only the
    // boolean, so the new key falls back to it (plan-censor-who §1.1).
    censorWho = FilterOps.whoOrNull(getString(FilterWorker.KEY_CENSOR_WHO))
        ?: FilterOps.whoFromLegacy(getBoolean(FilterWorker.KEY_CENSOR_WOMEN, false)),
    wholeFrameBlur = getBoolean(FilterWorker.KEY_WHOLE_FRAME, false),
    bodyBlur = getBoolean(FilterWorker.KEY_BODY_BLUR, false),
    bodyPrecise = getBoolean(FilterWorker.KEY_BODY_PRECISE, false),
    // Absent means an older queued job, whose NSFW gate was always on.
    censorNsfw = getBoolean(FilterWorker.KEY_CENSOR_NSFW, true),
    strictness = getInt(FilterWorker.KEY_STRICTNESS, FilterOps.DEFAULT_STRICTNESS),
    blurAmount = getInt(FilterWorker.KEY_BLUR_AMOUNT, 60),
    grayscale = getBoolean(FilterWorker.KEY_GRAYSCALE, false),
    solidColor = getInt(FilterWorker.KEY_SOLID_COLOR, FilterOps.BLUR),
    keepStems = getString(FilterWorker.KEY_KEEP_STEMS) ?: "vocals",
)
