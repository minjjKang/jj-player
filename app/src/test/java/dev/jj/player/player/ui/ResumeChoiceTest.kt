package dev.jj.player.player.ui

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ResumeChoiceTest {
    @Test
    fun primaryPreparesAtExactPositionAndBothChoicesPromote() = runBlocking {
        for (resume in listOf(true, false)) {
            val choice = ResumeChoice(12_345L)
            assertEquals(ResumeChoice.Start(12_345L, false), choice.start(canPreparePaused = true))
            val promotion = async(start = CoroutineStart.UNDISPATCHED) { choice.awaitResume() }
            assertFalse(promotion.isCompleted)
            choice.choose(resume)
            assertEquals(resume, promotion.await())
        }
    }

    @Test
    fun earlyChoiceSetsPrimaryOpenPositionWithoutSecondOpen() = runBlocking {
        for (resume in listOf(true, false)) {
            val choice = ResumeChoice(12_345L)
            choice.choose(resume)
            assertEquals(ResumeChoice.Start(if (resume) 12_345L else 0L, true), choice.start(true))
        }
    }

    @Test
    fun upfrontVlcWaitsForChoiceBeforeOpening() = runBlocking {
        for (resume in listOf(true, false)) {
            val choice = ResumeChoice(12_345L)
            val open = async(start = CoroutineStart.UNDISPATCHED) { choice.start(canPreparePaused = false) }
            assertFalse(open.isCompleted)
            choice.choose(resume)
            assertEquals(ResumeChoice.Start(if (resume) 12_345L else 0L, true), open.await())
        }
    }
}
