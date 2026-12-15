package com.yavin.parcelonmap.ui.parcel.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelRouteReplayRestorationTest {
    @Test
    fun `recreated map resumes the current replay across segment changes`() {
        val initial = ParcelRouteReplayState(
            phase = ParcelRouteReplayPhase.DrawingRoute,
            currentSegmentIndex = 1,
            runId = 7
        )
        assertTrue(initial.copy(currentSegmentIndex = 2).isRestoredReplay(initial))
    }

    @Test
    fun `new replay after restored replay uses normal camera startup`() {
        val initial = ParcelRouteReplayState(phase = ParcelRouteReplayPhase.DrawingRoute, runId = 7)
        val finished = initial.copy(phase = ParcelRouteReplayPhase.Finished)
        val next = ParcelRouteReplayState(phase = ParcelRouteReplayPhase.MovingToStart, runId = 8)
        assertFalse(finished.isRestoredReplay(initial))
        assertFalse(next.isRestoredReplay(initial))
        assertFalse(next.copy(phase = ParcelRouteReplayPhase.DrawingRoute).isRestoredReplay(initial))
    }

    @Test
    fun `first replay on an idle map is not a restored replay`() {
        val initial = ParcelRouteReplayState()
        val first = ParcelRouteReplayState(phase = ParcelRouteReplayPhase.MovingToStart, runId = 1)
        assertFalse(first.isRestoredReplay(initial))
    }
}
