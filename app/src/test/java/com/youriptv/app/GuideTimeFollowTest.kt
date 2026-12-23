package com.youriptv.app

import com.youriptv.app.data.Program
import com.youriptv.app.ui.GuideNavigation
import com.youriptv.app.ui.GuideTimeFollow
import com.youriptv.app.ui.GuideTimePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class GuideTimeFollowTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    @Test fun anIdleGuideSelectsTheNewProgrammeWhenTheOldOneEnds() {
        val follow = GuideTimeFollow()
        val programmes = listOf(Program("a", 0, hour, "Finished"), Program("a", hour, 2 * hour, "On air"))
        val before = follow.openAtNow(hour - minute)
        assertEquals("Finished", GuideNavigation.programAt(programmes, before.focusTime)?.title)
        val after = follow.refreshedPosition(hour, before)
        assertEquals("On air", GuideNavigation.programAt(programmes, after.focusTime)?.title)
        assertEquals(hour, after.focusTime)
    }

    @Test fun theVisibleTimeWindowAdvancesAtTheNextHalfHour() {
        val follow = GuideTimeFollow()
        val before = follow.openAtNow(29 * minute + 59_999)
        assertEquals(0L, before.windowStart)
        val after = follow.refreshedPosition(30 * minute, before)
        assertEquals(30 * minute, after.windowStart)
        assertEquals(30 * minute, after.focusTime)
    }

    @Test fun returningAfterAnOvernightAbsenceUsesTheCurrentClockRatherThanTheOldViewport() {
        val follow = GuideTimeFollow()
        val before = follow.openAtNow(97 * minute)
        val now = day + 158 * minute
        val after = follow.refreshedPosition(now, before)
        assertEquals(now, after.focusTime)
        assertEquals(day + 150 * minute, after.windowStart)
    }

    @Test fun explicitPastAndFutureBrowsingSurvivesTicksAndBackgroundRefreshes() {
        for (selectedTime in listOf(hour, 3 * day)) {
            val follow = GuideTimeFollow()
            follow.openAtNow(day)
            follow.browseTime()
            val chosen = GuideTimePosition(selectedTime + minute, selectedTime)
            assertSame(chosen, follow.refreshedPosition(day + minute, chosen))
            assertSame(chosen, follow.refreshedPosition(2 * day, chosen))
        }
    }

    @Test fun jumpToNowReleasesAPinnedProgrammeAndRestoresAutomaticAdvance() {
        val follow = GuideTimeFollow()
        follow.browseTime()
        val pinned = GuideTimePosition(hour, hour)
        assertSame(pinned, follow.refreshedPosition(day, pinned))
        val opened = follow.openAtNow(day + minute)
        assertEquals(day + minute, opened.focusTime)
        val later = follow.refreshedPosition(day + 31 * minute, opened)
        assertEquals(day + 31 * minute, later.focusTime)
        assertEquals(day + 30 * minute, later.windowStart)
    }

    @Test fun forwardAndBackwardClockCorrectionsMoveAnOnAirGuideWithoutElapsedTimeArithmetic() {
        val follow = GuideTimeFollow()
        val before = follow.openAtNow(day)
        val forward = follow.refreshedPosition(day + 8 * hour + minute, before)
        assertEquals(day + 8 * hour + minute, forward.focusTime)
        assertEquals(day + 8 * hour, forward.windowStart)
        val backward = follow.refreshedPosition(day - hour + minute, forward)
        assertEquals(day - hour + minute, backward.focusTime)
        assertEquals(day - hour, backward.windowStart)
    }

    @Test fun aClockCorrectionCannotReplaceADeliberatelySelectedArchiveTime() {
        val follow = GuideTimeFollow()
        follow.openAtNow(day)
        follow.browseTime()
        val archive = GuideTimePosition(day - hour + minute, day - hour)
        assertSame(archive, follow.refreshedPosition(day + 10 * hour, archive))
        assertSame(archive, follow.refreshedPosition(day - 10 * hour, archive))
    }
}
