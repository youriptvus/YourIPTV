package com.youriptv.app.ui

/** Keeps one held Back consumed across the old and new windows during navigation. */
internal class BackHoldContinuation {
    private var capturedDownTime: Long? = null

    fun capture(downTime: Long) { capturedDownTime = downTime }

    fun consume(downTime: Long, initialDown: Boolean, release: Boolean, canceled: Boolean): Boolean {
        if (initialDown) {
            capturedDownTime = null
            return false
        }
        if (capturedDownTime != downTime) return false
        // Focus transfer cancels the old window's key before the physical button is released.
        // Keep consuming the same hold in the new window until its real release arrives.
        if (release && !canceled) capturedDownTime = null
        return true
    }
}
