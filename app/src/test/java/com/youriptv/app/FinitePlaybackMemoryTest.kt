package com.youriptv.app

import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import com.youriptv.app.ui.FinitePlaybackMemory
import org.junit.Assert.*
import org.junit.Test

class FinitePlaybackMemoryTest {
    private val now = 1_800_000_000_000L
    private val live = MediaItem(playlistId = 7, kind = ItemKind.LIVE, name = "Channel", group = "News",
        url = "https://example.test/live/1.ts", catchupDays = 2)
    private val archive = live.copy(kind = ItemKind.MOVIE, url = "https://example.test/archive/1.ts", isCatchup = true,
        catchupChannelUrl = live.url, catchupProgramStart = now - 3_600_000, catchupProgramEnd = now - 1_800_000)
    private val movie = live.copy(kind = ItemKind.MOVIE, url = "https://example.test/movie/1.mp4")

    private fun remember(memory: FinitePlaybackMemory, item: MediaItem = archive, position: Long = 65_000,
                         playing: Boolean = false): FinitePlaybackMemory.Snapshot {
        val token = memory.beginPlayback()
        return memory.capture(token, listOf(item), 0, item.url, position, playing, "source-account-a", false)!!
    }

    @Test fun pausedArchiveRetainsItsExactPositionAndPlaybackChoice() {
        val memory = FinitePlaybackMemory()
        val value = remember(memory)
        assertEquals(65_000L, value.resume.positionMs)
        assertFalse(value.resume.playWhenReady)
        assertEquals(archive, value.item)
        assertSame(value, memory.remembered())
    }

    @Test fun captureRequiresTheActuallyAttachedQueueItem() {
        val memory = FinitePlaybackMemory()
        val token = memory.beginPlayback()
        assertNull(memory.capture(token, listOf(archive), 0, live.url, 10, true, "source", false))
        assertNull(memory.capture(token, listOf(archive), 1, archive.url, 10, true, "source", false))
        assertNull(memory.capture(token, listOf(archive), 0, archive.url, 10, true, "", false))
        assertNull(memory.remembered())
    }

    @Test fun laterOldWindowCaptureCannotOverwriteANewerStream() {
        val memory = FinitePlaybackMemory()
        val old = remember(memory)
        val newer = remember(memory, movie, position = 123_456, playing = true)
        assertNull(memory.capture(old.token, old.queue, old.index, archive.url, 99_000, false, old.sourceIdentity, false))
        memory.forget(old.token)
        assertSame(newer, memory.remembered())
    }

    @Test fun aNewLiveOrLocalFullscreenCannotResurrectAnOlderArchive() {
        val memory = FinitePlaybackMemory()
        remember(memory)
        var token = memory.beginPlayback()
        assertNull(memory.remembered())
        assertNull(memory.capture(token, listOf(live), 0, live.url, 0, true, "source", false))
        remember(memory)
        val local = movie.copy(isLocal = true)
        token = memory.beginPlayback()
        assertNull(memory.capture(token, listOf(local), 0, local.url, 5, false, "source", false))
        assertNull(memory.remembered())
    }

    @Test fun completionClearsTheStoredReturnInsteadOfRestartingIt() {
        val memory = FinitePlaybackMemory()
        val value = remember(memory)
        assertNull(memory.capture(value.token, value.queue, value.index, archive.url, 120_000, false,
            value.sourceIdentity, ended = true))
        assertNull(memory.remembered())
    }

    @Test fun recreatedEpisodeUsesItsCapturedQueueAndIndexRatherThanAnotherGlobalQueue() {
        val memory = FinitePlaybackMemory()
        val first = movie.copy(kind = ItemKind.EPISODE, url = "episode-1", seriesUrl = "series-1", episode = 1)
        val second = first.copy(url = "episode-2", episode = 2)
        val queue = mutableListOf(first, second)
        val value = memory.capture(memory.beginPlayback(), queue, 1, second.url, 90_000, false, "source", false)!!
        queue.clear()
        assertEquals(1, value.index)
        assertEquals(second, value.item)
        assertEquals(listOf(first, second), value.queue)
    }

    @Test fun sourceChangesDeletionAndHiddenCategoriesInvalidateReturn() {
        val value = remember(FinitePlaybackMemory())
        assertNull(FinitePlaybackMemory.refreshed(value, "rotated-password-or-source", live, false, now))
        assertNull(FinitePlaybackMemory.refreshed(value, null, live, false, now))
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, null, false, now))
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live, true, now))
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live.copy(playlistId = 8), false, now))
    }

    @Test fun archiveRefreshUsesItsCurrentOriginCategoryAndRetention() {
        val value = remember(FinitePlaybackMemory())
        val refreshed = FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live.copy(group = "Now locked"), false, now)!!
        assertEquals("Now locked", refreshed.item.group)
        assertEquals(value.resume, refreshed.resume)
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live.copy(url = "another-channel"), false, now))
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live.copy(catchupDays = 0), false, now))
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, live, false, now + 3 * 86_400_000L))
    }

    @Test fun xtreamEpisodeRequiresItsCurrentSeriesParentCategory() {
        val episode = movie.copy(kind = ItemKind.EPISODE, seriesUrl = "series-1", season = 2, episode = 4)
        val value = remember(FinitePlaybackMemory(), episode)
        val parent = movie.copy(kind = ItemKind.SERIES, url = "series-1", group = "Fresh category")
        val refreshed = FinitePlaybackMemory.refreshed(value, value.sourceIdentity, parent, false, now)!!
        assertEquals("Fresh category", refreshed.item.group)
        assertEquals(4, refreshed.item.episode)
        assertEquals(episode.url, refreshed.item.url)
        assertNull(FinitePlaybackMemory.refreshed(value, value.sourceIdentity, parent.copy(url = "other-series"), false, now))
    }

    @Test fun resumePointSurvivesPeeksAndIsConsumedExactlyOnce() {
        val resume = FinitePlaybackMemory.ResumeOnce()
        val point = FinitePlaybackMemory.ResumePoint(archive.playlistId, archive.url, 65_000, false)
        resume.set(point)
        assertEquals(point, resume.peek(archive))
        assertEquals(point, resume.peek(archive))
        assertEquals(point, resume.take(archive))
        assertNull(resume.take(archive))
    }

    @Test fun resumeCannotSpillIntoAnotherEpisodeOrPlaylist() {
        val resume = FinitePlaybackMemory.ResumeOnce()
        val point = FinitePlaybackMemory.ResumePoint(movie.playlistId, movie.url, 45_000, true)
        resume.set(point)
        assertNull(resume.take(movie.copy(url = "next-episode")))
        assertNull(resume.peek(movie))
        resume.set(point)
        assertNull(resume.take(movie.copy(playlistId = 8)))
    }

    @Test fun explicitBeginningAndNextCanClearAnUnconsumedResume() {
        val resume = FinitePlaybackMemory.ResumeOnce()
        resume.set(FinitePlaybackMemory.ResumePoint(movie.playlistId, movie.url, 45_000, false))
        resume.clear()
        assertNull(resume.take(movie))
    }

    @Test fun currentPreviewOutranksStoredFiniteButFiniteOutranksRememberedLive() {
        assertEquals(FinitePlaybackMemory.ReturnTarget.LIVE_PREVIEW,
            FinitePlaybackMemory.target(false, true, true, true))
        assertEquals(FinitePlaybackMemory.ReturnTarget.FINITE,
            FinitePlaybackMemory.target(false, false, true, true))
        assertEquals(FinitePlaybackMemory.ReturnTarget.ACTIVE_PLAYER,
            FinitePlaybackMemory.target(true, false, true, true))
        assertEquals(FinitePlaybackMemory.ReturnTarget.LAST_LIVE,
            FinitePlaybackMemory.target(false, false, false, true))
    }
}
