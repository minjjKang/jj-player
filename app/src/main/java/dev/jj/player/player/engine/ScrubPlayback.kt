package dev.jj.player.player.engine

import kotlin.math.abs

internal class ScrubPlayback(
    private val pause: () -> Unit,
    private val play: () -> Unit,
    private val setScrubbing: (Boolean) -> Unit,
    private val seek: (Long, Boolean) -> Unit
) {
    private var resumeAfterScrub: Boolean? = null
    private var lastPreview: Pair<Long, Boolean>? = null
    private var fingerPositionMs: Long? = null
    private var audioPrepared = false
    var settledTargetMs: Long? = null
        private set
    private var lastMoveMs = 0L
    private var rapidMotion = false
    private var velocity = 0.0
    private var latencyMs: Double? = null
    private var restartBudgetMs: Long? = null
    private var forwardBudgetMs: Long? = null

    // Media3 may skip any queued preview. Associate feedback with the seek whose
    // PTS actually came out, even if several newer finger inputs have arrived.
    private data class Submission(val position: Long, val time: Long, val preroll: Long, val continuing: Boolean)
    private val submissions = ArrayDeque<Submission>()

    val isActive get() = resumeAfterScrub != null
    val settleDelayMs get() = if (rapidMotion) 140L else 70L
    val willResume get() = resumeAfterScrub == true

    fun begin(wasPlaying: Boolean) {
        if (isActive) return
        resumeAfterScrub = wasPlaying
        pause()
        setScrubbing(true)
    }

    fun preview(targetMs: Long, fast: Boolean) {
        if (!isActive) return
        val preview = targetMs to fast
        if (lastPreview == preview) return
        resumeScrubbing()
        lastPreview = preview
        seek(targetMs, fast)
    }

    fun observeFrame(positionMs: Long, timeMs: Long, frameDurationMs: Long, lowResolution: Boolean) {
        var best = -1
        var distance = frameDurationMs + 1
        for (i in submissions.indices) {
            val submitted = submissions[i]
            val error = abs(submitted.position - positionMs)
            if (submitted.time <= timeMs && error < distance) {
                best = i
                distance = error
            }
        }
        if (best < 0) return
        repeat(best) { submissions.removeFirst() }
        val sample = submissions.removeFirst()
        val elapsed = (timeMs - sample.time).coerceAtLeast(1)
        latencyMs = latencyMs?.let { 0.65 * it + 0.35 * elapsed.coerceAtMost(90) }
            ?: elapsed.coerceAtMost(90).toDouble()
        if (sample.preroll < 80) return
        val goal = if (lowResolution) 28.0 else 42.0
        val budget = decodeBudget(lowResolution, sample.continuing)
        // A cheap short seek gives only a lower bound on throughput. Grow from
        // that evidence gradually, but cut expensive decode runs immediately.
        val affordable = sample.preroll * goal / elapsed
        val next = when {
            elapsed > goal -> maxOf(budget * 0.55, minOf(budget.toDouble(), affordable))
            else -> maxOf(budget.toDouble(), minOf(budget * 1.35, affordable))
        }.toLong().coerceIn(120L, if (lowResolution) 6_000L else 2_400L)
        if (sample.continuing) forwardBudgetMs = next else restartBudgetMs = next
    }

    private fun decodeBudget(lowResolution: Boolean, continuing: Boolean): Long = if (continuing) {
        forwardBudgetMs ?: if (lowResolution) 480L else 240L
    } else {
        restartBudgetMs ?: if (lowResolution) 3_600L else 1_200L
    }

    fun predictedPosition(targetMs: Long, nowMs: Long, durationMs: Long, lowResolution: Boolean): Long {
        val previous = fingerPositionMs ?: return targetMs
        val elapsed = nowMs - lastMoveMs
        if (elapsed !in 1..100 || durationMs <= 0) return targetMs
        val speed = (targetMs - previous).toDouble() / elapsed
        if (speed * velocity <= 0 || abs(speed) < 1.0) return targetMs
        val horizon = (latencyMs ?: if (lowResolution) 12.0 else 30.0).coerceIn(4.0, 50.0)
        val lead = minOf(abs(speed), abs(velocity)) * horizon
        val offset = lead.coerceAtMost(2_400.0).toLong()
        return (targetMs + if (speed > 0) offset else -offset).coerceIn(0, durationMs)
    }

    fun move(
        targetMs: Long, syncMs: Long?, snap: Boolean, lowResolution: Boolean = false,
        displayedMs: Long? = null, precedingSyncMs: Long? = null, nowMs: Long = 0L,
        aimMs: Long = targetMs, followingSyncMs: Long? = null
    ) {
        if (!isActive) return
        val previous = fingerPositionMs
        if (!snap && previous == targetMs) return
        settledTargetMs = null
        resumeScrubbing()
        fingerPositionMs = targetMs
        if (targetMs != previous) {
            val elapsedMs = (nowMs - lastMoveMs).coerceAtLeast(1L)
            rapidMotion = previous != null && abs(targetMs - previous) > 3 * elapsedMs
            velocity = if (!snap && previous != null && nowMs > lastMoveMs && elapsedMs <= 100) {
                (targetMs - previous).toDouble() / elapsedMs
            } else 0.0
            lastMoveMs = nowMs
        }
        if (!snap && previous == null && targetMs == displayedMs) return
        val forward = previous != null && targetMs > previous
        val continuing = (forward || previous == null) && displayedMs != null && precedingSyncMs != null &&
            displayedMs + 1 >= precedingSyncMs && displayedMs < aimMs
        if (continuing && rapidMotion && velocity != 0.0 && forwardBudgetMs == null) {
            forwardBudgetMs = if (lowResolution) 800L else 640L
        }
        val budget = decodeBudget(lowResolution, continuing)
        val position = when {
            snap || syncMs == null -> syncMs ?: targetMs
            continuing -> {
                val step = minOf(aimMs, requireNotNull(displayedMs) + budget)
                if (abs(aimMs - syncMs) < aimMs - step) syncMs else step
            }
            previous == null -> {
                if (displayedMs != null && targetMs < displayedMs && precedingSyncMs != null &&
                    targetMs - precedingSyncMs in 0..minOf(budget, 480L)
                ) targetMs else syncMs
            }
            displayedMs == null -> {
                val preroll = if (!forward) 60L else if (lowResolution) 320L else 160L
                targetMs.coerceIn(syncMs, syncMs + preroll)
            }
            precedingSyncMs == null -> syncMs
            // When jumping forward across a GOP boundary on high-res video, land on a
            // keyframe first (~35ms) instead of paying a multi-frame GOP-restart stall.
            forward && !lowResolution -> syncMs
            // A sync close to the finger is a cheaper first frame after a GOP jump.
            abs(aimMs - syncMs) <= (if (lowResolution) 60L else 200L) -> syncMs
            else -> {
                val offset = (aimMs - precedingSyncMs).coerceAtLeast(0)
                // Compress the expensive tail of a long GOP. A hard cap would
                // submit the same position for the entire tail during a reverse drag.
                val length = followingSyncMs?.minus(precedingSyncMs)?.takeIf { it > 0 }
                val affordable = affordableOffset(offset, budget, length)
                val step = precedingSyncMs + affordable
                if (abs(aimMs - syncMs) < abs(aimMs - step)) syncMs else step
            }
        }
        // Keep the submitted frame when switching strategies would reverse motion.
        val submitted = lastPreview?.first
        val anchor = submitted ?: displayedMs
        val from = previous ?: displayedMs
        if (!snap && from != null && anchor != null &&
            ((targetMs > from && position < anchor) || (targetMs < from && position > anchor))
        ) return
        val fast = syncMs == null || position == syncMs
        if (submitted == position && lastPreview?.second == fast) return
        val start = if (continuing) displayedMs else precedingSyncMs
        if (submissions.size == 32) submissions.removeFirst()
        submissions.addLast(Submission(position, nowMs, if (fast || start == null) 0 else position - start, continuing))
        preview(position, fast)
    }

    private fun affordableOffset(offset: Long, budget: Long, gopLength: Long?): Long {
        if (gopLength == null || gopLength <= budget) return minOf(offset, budget)
        // At this point the next sync is closer than the deepest affordable frame.
        val switchAt = budget + (gopLength - budget) / 2
        val knee = budget * 2 / 3
        if (offset <= knee) return offset
        val fraction = (offset - knee).toDouble() / (switchAt - knee)
        return knee + ((budget - knee) * fraction.coerceAtMost(1.0)).toLong()
    }

    fun settle() {
        rapidMotion = false
        velocity = 0.0
        fingerPositionMs?.let {
            preview(it, fast = false)
            if (willResume) settledTargetMs = it
        }
    }

    fun prepareAudioIfSettled(frameMs: Long, frameDurationMs: Long) {
        val target = settledTargetMs ?: return
        if (!willResume || audioPrepared || lastPreview != (target to false) ||
            kotlin.math.abs(frameMs - target) > frameDurationMs) return
        audioPrepared = true
        setScrubbing(false)
    }

    private fun resumeScrubbing() {
        if (audioPrepared) {
            audioPrepared = false
            setScrubbing(true)
        }
    }

    fun cancelResume() {
        if (isActive) resumeAfterScrub = false
    }

    fun commit(
        positionMs: Long, syncMs: Long? = null, displayedMs: Long? = null,
        nowMs: Long = 0L, currentMs: Long? = null, precedingSyncMs: Long? = null,
        followingSyncMs: Long? = null, warmTarget: (Long) -> Unit = {}
    ) {
        // Exiting scrub mode drains Media3's pending slot. Replace a stale drag
        // target before the drain so that decoder work goes toward the release.
        val exactPending = lastPreview == (positionMs to false)
        val tolerance = if (willResume) 32L else 0L
        val displayedSync = syncMs != null && lastPreview == (syncMs to true) &&
            displayedMs != null && abs(displayedMs - syncMs) <= tolerance
        val releaseLimit = if (displayedSync && precedingSyncMs != null && followingSyncMs != null &&
            positionMs in precedingSyncMs..followingSyncMs && (syncMs == precedingSyncMs || syncMs == followingSyncMs) &&
            followingSyncMs - precedingSyncMs > 6_500
        ) minOf((followingSyncMs - precedingSyncMs) / 2, 4_500L) else 2_900L
        val fast = !exactPending && syncMs != null && (syncMs == positionMs ||
            (willResume && rapidMotion && nowMs - lastMoveMs in 0L until 140 && abs(syncMs - positionMs) <= releaseLimit))
        val target = if (fast) requireNotNull(syncMs) else positionMs
        warmTarget(target)
        // The player position can reflect a queued seek before the codec produces it.
        // Reuse a rendered frame only when the pending request agrees with it.
        val submitted = lastPreview
        val pendingMs = submitted?.first ?: currentMs
        val canReuse = pendingMs != null && displayedMs != null &&
            abs(pendingMs - target) <= tolerance && abs(displayedMs - target) <= tolerance &&
            (submitted?.second != true || syncMs == submitted.first) &&
            (fast || pendingMs == positionMs)
        if (!canReuse) preview(target, fast)
        end()
    }

    fun end(finalPositionMs: Long? = null, resumePlayback: Boolean = true) {
        val shouldResume = resumeAfterScrub ?: return
        resumeAfterScrub = null
        fingerPositionMs = null
        rapidMotion = false
        velocity = 0.0
        latencyMs = null
        restartBudgetMs = null
        forwardBudgetMs = null
        submissions.clear()
        lastPreview = null
        settledTargetMs = null
        if (!audioPrepared) setScrubbing(false)
        audioPrepared = false
        // Submit the exact final position after Media3 drains its queued preview seek.
        finalPositionMs?.let { seek(it, false) }
        if (resumePlayback && shouldResume) play()
    }
}
