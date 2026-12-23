package com.youriptv.app.ui

/** Only explicit time browsing pins the guide; ordinary refreshes keep an on-air guide current. */
internal class GuideTimeFollow {
    private var followingNow = true

    fun openAtNow(now: Long): GuideTimePosition {
        followingNow = true
        return GuideNavigation.openingPosition(now)
    }

    fun browseTime() { followingNow = false }

    /** Also used after a background absence or a wall-clock correction; no elapsed-time guess is needed. */
    fun refreshedPosition(now: Long, current: GuideTimePosition): GuideTimePosition =
        if (followingNow) GuideNavigation.openingPosition(now) else current
}
