package com.youriptv.app.ui

import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem

/** Browsing position is independent of the channel playing in the preview. */
data class LiveListingReturn(
    val playlistId: Long,
    val sourceIdentity: String,
    val categoryKey: String,
    val focusedUrl: String?,
) {
    fun matches(id: Long, identity: String): Boolean = playlistId > 0 && playlistId == id &&
        sourceIdentity.isNotBlank() && sourceIdentity == identity

    fun categoryIndex(visibleKeys: List<String>): Int = visibleKeys.indexOf(categoryKey)

    /** A detached/rebound category row must not make Android choose the first category for RIGHT/OK. */
    fun unfocusedCategoryIndex(visibleKeys: List<String>, hasKeyboardFocus: Boolean): Int =
        if (hasKeyboardFocus) -1 else categoryIndex(visibleKeys)

    companion object {
        /** A missing/hidden row falls back normally; an old list position never selects another channel. */
        fun focusedIndex(items: List<MediaItem>, playlistId: Long, url: String): Int =
            if (playlistId <= 0 || url.isBlank()) -1 else items.indexOfFirst {
                it.playlistId == playlistId && it.url == url && it.kind == ItemKind.LIVE && !it.isCatchup && !it.isLocal
            }
    }
}

/** Readiness for deferred TV category focus, with later navigation taking priority. */
internal class LiveCategoryFocus(val categoryKey: String, private val input: Long, private val navigation: Long) {
    enum class Step { WAIT, FOCUS, FOCUS_FROM_TOUCH, COMPLETE, CANCEL }

    fun step(visibleKeys: List<String>, currentInput: Long, currentNavigation: Long,
             windowReady: Boolean, layoutReady: Boolean, boundKey: String?, hasFocus: Boolean,
             touchMode: Boolean = false): Step = when {
        currentInput != input || currentNavigation != navigation || categoryKey !in visibleKeys -> Step.CANCEL
        !windowReady || !layoutReady || boundKey != categoryKey -> Step.WAIT
        hasFocus -> Step.COMPLETE
        touchMode -> Step.FOCUS_FROM_TOUCH
        else -> Step.FOCUS
    }
}
