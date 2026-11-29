package com.youriptv.app.ui

import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import com.youriptv.app.data.WatchPolicy
import com.youriptv.app.data.Catchup

/** One process's last fullscreen playback. No Activity, PIN grant or persisted media URL is retained. */
internal class FinitePlaybackMemory {
    enum class ReturnTarget { ACTIVE_PLAYER, LIVE_PREVIEW, FINITE, LAST_LIVE, NONE }
    data class ResumePoint(val playlistId: Long, val url: String, val positionMs: Long, val playWhenReady: Boolean) {
        fun matches(item: MediaItem) = playlistId == item.playlistId && url == item.url
    }

    data class Snapshot(
        val token: Long, val queue: List<MediaItem>, val index: Int,
        val sourceIdentity: String, val resume: ResumePoint,
    ) {
        val item get() = queue[index]
    }

    class ResumeOnce {
        private var pending: ResumePoint? = null
        fun set(point: ResumePoint) { pending = point }
        fun clear() { pending = null }
        fun peek(item: MediaItem) = pending?.takeIf { it.matches(item) }
        fun take(item: MediaItem): ResumePoint? = pending.also { pending = null }?.takeIf { it.matches(item) }
    }

    private var generation = 0L
    private var snapshot: Snapshot? = null

    /** A newly attached fullscreen stream supersedes an older stream, including an older finite return. */
    fun beginPlayback(): Long { snapshot = null; return ++generation }

    fun capture(
        token: Long, queue: List<MediaItem>, index: Int, attachedMediaId: String?,
        positionMs: Long, playWhenReady: Boolean, sourceIdentity: String, ended: Boolean,
    ): Snapshot? {
        if (token != generation) return null
        val item = queue.getOrNull(index)
        if (item == null || !eligible(item) || attachedMediaId != item.url || sourceIdentity.isBlank() || ended) {
            snapshot = null
            return null
        }
        return Snapshot(token, queue.toList(), index, sourceIdentity,
            ResumePoint(item.playlistId, item.url, positionMs.coerceAtLeast(0), playWhenReady)).also { snapshot = it }
    }

    fun remembered() = snapshot
    fun isCurrent(value: Snapshot) = value.token == generation && snapshot?.token == value.token
    fun discard(value: Snapshot) { if (isCurrent(value)) snapshot = null }
    fun forget(token: Long) { if (token == generation) snapshot = null }

    companion object {
        fun eligible(item: MediaItem) = !item.isLocal &&
            (item.isCatchup || item.kind == ItemKind.MOVIE || item.kind == ItemKind.EPISODE)

        /** The caller resolves the current catalogue row (archive channel or Xtream series parent). */
        fun refreshed(value: Snapshot, sourceIdentity: String?, fresh: MediaItem?, hidden: Boolean,
                      now: Long = System.currentTimeMillis()): Snapshot? {
            val old = value.item
            if (!eligible(old) || hidden || sourceIdentity != value.sourceIdentity || sourceIdentity.isNullOrBlank() ||
                fresh == null || fresh.playlistId != old.playlistId) return null
            val item = when {
                old.isCatchup -> if (old.catchupChannelUrl.isNotBlank() && fresh.kind == ItemKind.LIVE &&
                    fresh.url == old.catchupChannelUrl && Catchup.available(fresh.catchupDays,
                        old.catchupProgramStart, old.catchupProgramEnd, now)) old.copy(group = fresh.group) else return null
                fresh.kind == old.kind && fresh.url == old.url -> WatchPolicy.refreshed(old, fresh)
                old.kind == ItemKind.EPISODE && fresh.kind == ItemKind.SERIES && old.seriesUrl.isNotBlank() &&
                    fresh.url == old.seriesUrl -> old.copy(group = fresh.group)
                else -> return null
            }
            return value.copy(queue = value.queue.mapIndexed { index, row -> if (index == value.index) item else row })
        }

        fun target(activePlayer: Boolean, livePreview: Boolean, finite: Boolean, lastLive: Boolean) = when {
            activePlayer -> ReturnTarget.ACTIVE_PLAYER
            livePreview -> ReturnTarget.LIVE_PREVIEW
            finite -> ReturnTarget.FINITE
            lastLive -> ReturnTarget.LAST_LIVE
            else -> ReturnTarget.NONE
        }
    }
}
