package dev.jj.player.player.ui

import kotlinx.coroutines.CompletableDeferred

/** One choice per request. Playback can prepare while the dialog is open. */
internal class ResumeChoice(private val savedPositionMs: Long) {
    private val choice = CompletableDeferred<Boolean>()

    fun choose(resume: Boolean) {
        choice.complete(resume)
    }

    data class Start(val positionMs: Long, val autoPlay: Boolean)

    suspend fun start(): Start {
        if (!choice.isCompleted) return Start(savedPositionMs, autoPlay = false)
        return Start(if (choice.await()) savedPositionMs else 0L, autoPlay = true)
    }

    suspend fun awaitResume() = choice.await()
}
