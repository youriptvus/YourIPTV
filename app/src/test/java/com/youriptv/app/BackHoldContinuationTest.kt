package com.youriptv.app

import com.youriptv.app.ui.BackHoldContinuation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackHoldContinuationTest {
    @Test
    fun canceledOldWindowReleaseDoesNotLeakTheRealReleaseIntoThePlayer() {
        val hold = BackHoldContinuation()
        hold.capture(100L)
        assertTrue(hold.consume(100L, initialDown = false, release = true, canceled = true))
        assertTrue(hold.consume(100L, initialDown = false, release = false, canceled = false))
        assertTrue(hold.consume(100L, initialDown = false, release = true, canceled = false))
        assertFalse(hold.consume(100L, initialDown = false, release = true, canceled = false))
    }

    @Test
    fun holdWithoutRepeatsSurvivesMultipleWindowCancellations() {
        val hold = BackHoldContinuation()
        hold.capture(200L)
        repeat(3) {
            assertTrue(hold.consume(200L, initialDown = false, release = true, canceled = true))
        }
        assertTrue(hold.consume(200L, initialDown = false, release = true, canceled = false))
    }

    @Test
    fun aFreshPressAfterCancellationCanStillPerformNormalBack() {
        val hold = BackHoldContinuation()
        hold.capture(300L)
        assertTrue(hold.consume(300L, initialDown = false, release = true, canceled = true))
        assertFalse(hold.consume(400L, initialDown = true, release = false, canceled = false))
        assertFalse(hold.consume(400L, initialDown = false, release = true, canceled = false))
    }

    @Test
    fun anUnrelatedReleaseDoesNotClearTheCapturedHold() {
        val hold = BackHoldContinuation()
        hold.capture(500L)
        assertFalse(hold.consume(600L, initialDown = false, release = true, canceled = false))
        assertTrue(hold.consume(500L, initialDown = false, release = true, canceled = false))
    }

    @Test
    fun normalReleaseFinishesTheCaptureWithoutBlockingLaterKeys() {
        val hold = BackHoldContinuation()
        assertFalse(hold.consume(700L, initialDown = false, release = true, canceled = false))
        hold.capture(700L)
        assertTrue(hold.consume(700L, initialDown = false, release = true, canceled = false))
        assertFalse(hold.consume(700L, initialDown = false, release = false, canceled = false))
        assertFalse(hold.consume(800L, initialDown = true, release = false, canceled = false))
    }
}
