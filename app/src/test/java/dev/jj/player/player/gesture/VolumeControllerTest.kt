package dev.jj.player.player.gesture

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeControllerTest {
    @Test
    fun dragOnlyWritesChangedStepsAndRefreshesOnNextGesture() {
        var max = 10
        var step = 5
        var boost = 100
        var maxReads = 0
        var stepReads = 0
        val steps = mutableListOf<Int>()
        val boosts = mutableListOf<Int>()
        val controller = VolumeController(
            getMaxStep = { maxReads++; max },
            getStep = { stepReads++; step },
            setStep = { steps.add(it); step = it },
            setSoftwareVolume = { boosts.add(it); boost = it },
            getSoftwareVolume = { boost }
        )
        assertEquals(0.5f, controller.beginGesture(), 0f)
        repeat(100) { controller.applyLevel(0.6f) }
        controller.applyLevel(0.62f)
        controller.applyLevel(1f)
        controller.applyLevel(1.5f)
        controller.applyLevel(1.501f)
        controller.applyLevel(2.1f)
        assertEquals(listOf(6, 10), steps)
        assertEquals(listOf(150, 200), boosts)
        assertEquals(1, maxReads)
        assertEquals(1, stepReads)

        assertEquals(2f, controller.beginGesture(), 0f)
        controller.applyLevel(0.9f)
        assertEquals(9, step)
        assertEquals(100, boost)

        max = 20
        step = 5
        assertEquals(0.25f, controller.beginGesture(), 0f)
        controller.applyLevel(0.5f)
        assertEquals(10, step)
    }
}
