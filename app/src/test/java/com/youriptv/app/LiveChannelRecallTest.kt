package com.youriptv.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.LiveChannelRecall
import com.youriptv.app.data.LiveChannelReference
import com.youriptv.app.data.MediaItem
import com.youriptv.app.data.Settings
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class LiveChannelRecallTest {
    private val a = MediaItem(playlistId = 7, kind = ItemKind.LIVE, name = "Channel A", group = "News",
        url = "https://example.test/channel/a")
    private val b = a.copy(name = "Channel B", url = "https://example.test/channel/b")
    private val source = "source-account-a"
    private fun ref(item: MediaItem, identity: String = source) = LiveChannelReference(item.playlistId, item.url, identity)
    private fun pair() = LiveChannelRecall.remember(LiveChannelRecall.remember(LiveChannelRecall.State(), a, source), b, source)

    @Test fun firstChannelHasNoRecallAndASecondDistinctViewingRemembersIt() {
        val first = LiveChannelRecall.remember(LiveChannelRecall.State(), a, source)
        assertNull(LiveChannelRecall.previous(first, a))
        val second = LiveChannelRecall.remember(first, b, source)
        assertEquals(ref(a), LiveChannelRecall.previous(second, b))
    }

    @Test fun previewFullscreenHandoffsAndReconnectsDoNotReplaceThePreviousChannel() {
        var state = pair()
        repeat(4) { state = LiveChannelRecall.remember(state, b.copy(id = 900 + it.toLong()), source) }
        assertEquals(ref(a), LiveChannelRecall.previous(state, b))
    }

    @Test fun recallingAChannelTogglesBetweenTheLastTwoDistinctViewings() {
        var state = pair()
        repeat(4) {
            val next = if (it % 2 == 0) a else b
            val before = if (it % 2 == 0) b else a
            state = LiveChannelRecall.remember(state, next, source)
            assertEquals(ref(before), LiveChannelRecall.previous(state, next))
        }
    }

    @Test fun equalStreamUrlsInDifferentPlaylistsAreDifferentChannels() {
        val other = a.copy(playlistId = 8)
        val state = LiveChannelRecall.remember(LiveChannelRecall.remember(LiveChannelRecall.State(), a, source), other, "source-b")
        assertEquals(ref(a), LiveChannelRecall.previous(state, other))
        assertNull(LiveChannelRecall.resolve(ref(a), "source-b", other))
    }

    @Test fun moviesSeriesEpisodesArchivesAndRecordingsDoNotChangeLiveRecall() {
        val state = pair()
        val finite = listOf(a.copy(kind = ItemKind.MOVIE), a.copy(kind = ItemKind.SERIES),
            a.copy(kind = ItemKind.EPISODE), a.copy(isCatchup = true), a.copy(isLocal = true))
        for (item in finite) {
            assertEquals(state, LiveChannelRecall.remember(state, item, source))
            assertNull(LiveChannelRecall.previous(state, item))
        }
    }

    @Test fun incompleteOrUnrelatedCurrentChannelsCannotRecallStaleHistory() {
        val state = pair()
        assertNull(LiveChannelRecall.previous(state, a))
        assertNull(LiveChannelRecall.previous(state, b.copy(playlistId = 0)))
        assertNull(LiveChannelRecall.previous(state, b.copy(url = " ")))
        assertNull(LiveChannelRecall.previous(state.copy(previous = ref(a).copy(sourceIdentity = "")), b))
        assertNull(LiveChannelRecall.previous(state.copy(previous = ref(b)), b))
        assertEquals(LiveChannelRecall.State(), LiveChannelRecall.remember(state, b, ""))
    }

    @Test fun changingAnAccountDoesNotCarryItsOldChannelsIntoTheNewAccount() {
        val changed = LiveChannelRecall.remember(pair(), b, "replacement-account")
        assertNull(LiveChannelRecall.previous(changed, b))
        assertNull(LiveChannelRecall.resolve(ref(a), "replacement-account", a))
        assertNull(LiveChannelRecall.resolve(ref(a), "", a))
        assertNull(LiveChannelRecall.resolve(ref(a).copy(sourceIdentity = ""), source, a))
    }

    @Test fun resolutionUsesTheCurrentCatalogAndRejectsRemovedOrSubstitutedItems() {
        val refreshed = a.copy(id = 400, name = "New label", group = "New category")
        assertSame(refreshed, LiveChannelRecall.resolve(ref(a), source, refreshed))
        for (item in listOf(null, b, a.copy(playlistId = 8), a.copy(kind = ItemKind.MOVIE),
            a.copy(isCatchup = true), a.copy(isLocal = true))) {
            assertNull(LiveChannelRecall.resolve(ref(a), source, item))
        }
    }

    @Test fun deletionDropsOnlyReferencesOwnedByThatPlaylist() {
        val other = b.copy(playlistId = 8)
        val state = LiveChannelRecall.remember(LiveChannelRecall.remember(LiveChannelRecall.State(), a, source), other, "source-b")
        assertEquals(LiveChannelRecall.State(ref(other, "source-b")), LiveChannelRecall.forgetPlaylist(state, a.playlistId))
        assertEquals(LiveChannelRecall.State(previous = ref(a)), LiveChannelRecall.forgetPlaylist(state, other.playlistId))
        assertEquals(state, LiveChannelRecall.forgetPlaylist(state, 99))
    }

    @Test fun settingsReconstructionFinitePlaybackAndDuplicateLiveCallbacksRetainRecall() {
        val preferences = Preferences()
        Settings(preferences.context()).rememberLiveChannel(a, source)
        Settings(preferences.context()).rememberLiveChannel(b, source)
        val reopened = Settings(preferences.context())
        reopened.rememberLiveChannel(b.copy(kind = ItemKind.MOVIE), source)
        reopened.rememberLiveChannel(b.copy(kind = ItemKind.EPISODE), source)
        reopened.rememberLiveChannel(b, source)
        assertEquals(ref(a), Settings(preferences.context()).previousLiveChannel(b))
        reopened.rememberLiveChannel(a, source)
        assertEquals(ref(b), Settings(preferences.context()).previousLiveChannel(a))
        assertEquals(a.url, Settings(preferences.context()).lastChannelUrl)
        assertEquals(a.playlistId, Settings(preferences.context()).lastLivePlaylistId)
    }

    @Test fun eachDistinctViewingSynchronouslyCommitsTheWholePairAndStartupTuple() {
        val preferences = Preferences()
        val settings = Settings(preferences.context())
        settings.rememberLiveChannel(a, source)
        val commits = preferences.committed.size
        val applies = preferences.applies
        settings.rememberLiveChannel(b, source)
        assertEquals(commits + 1, preferences.committed.size)
        assertEquals(applies, preferences.applies)
        assertTrue(preferences.committed.last().containsAll(setOf("last_channel", "last_live_playlist",
            "live_recall_current_playlist", "live_recall_current_url", "live_recall_current_source",
            "live_recall_previous_playlist", "live_recall_previous_url", "live_recall_previous_source")))
        assertEquals(ref(a), Settings(preferences.context()).previousLiveChannel(b))
    }

    @Test fun historyStorageFailureDoesNotAbortLivePlaybackOrExposePrivateDetails() {
        val preferences = Preferences()
        val settings = Settings(preferences.context())
        val privateSource = "private-source-not-for-logs"
        settings.rememberLiveChannel(a, privateSource)
        val commits = preferences.committed.size
        preferences.failNextCommit = true
        // Synthetic sensitive-looking data makes exception interpolation observable; no real secret is used.
        val privateChannel = b.copy(url = b.url + "?test_credential=must-not-be-logged")
        settings.rememberLiveChannel(privateChannel, privateSource)
        assertEquals(1, preferences.failedCommits)
        assertEquals(commits + 1, preferences.committed.size)
        // Android applies the in-memory preference update even when its disk write fails.
        assertEquals(privateChannel.url, settings.lastChannelUrl)
        assertEquals(ref(a, privateSource), settings.previousLiveChannel(privateChannel))
        settings.rememberLiveChannel(privateChannel, privateSource)
        assertEquals(1, preferences.failedCommits)
    }
    @Test fun deletingOnePlaylistDoesNotEraseAnotherWithTheSameUrlAndNeverLeavesItsOwnUrls() {
        val preferences = Preferences()
        val other = a.copy(playlistId = 8)
        val settings = Settings(preferences.context())
        settings.rememberLiveChannel(a, source)
        settings.rememberLiveChannel(other, "source-b")
        settings.forgetPlaylist(a.playlistId, ownsLastChannel = true)
        assertEquals(other.playlistId, Settings(preferences.context()).lastLivePlaylistId)
        assertEquals(other.url, settings.lastChannelUrl)
        assertNull(settings.previousLiveChannel(other))
        settings.forgetPlaylist(other.playlistId, ownsLastChannel = false)
        assertEquals("", Settings(preferences.context()).lastChannelUrl)
        assertEquals(0L, Settings(preferences.context()).lastLivePlaylistId)
        assertFalse(preferences.preferences.all.keys.any { it.startsWith("live_recall_") })
    }

    @Test fun portableRestoreAndLegacyUrlAssignmentCannotImportOrRetainLocalRecall() {
        val preferences = Preferences()
        val settings = Settings(preferences.context())
        settings.rememberLiveChannel(a, source); settings.rememberLiveChannel(b, source)
        assertFalse(settings.backupValues().keys.any { it.startsWith("live_recall_") || it == "last_live_playlist" })
        settings.restoreValues(settings.backupValues() + mapOf("live_recall_previous_url" to a.url,
            "live_recall_previous_playlist" to 7, "live_recall_previous_source" to source))
        assertNull(Settings(preferences.context()).previousLiveChannel(b))
        assertEquals(0L, settings.lastLivePlaylistId)
        assertFalse(preferences.preferences.all.keys.any { it.startsWith("live_recall_") })
        settings.rememberLiveChannel(a, source); settings.rememberLiveChannel(b, source)
        settings.lastChannelUrl = a.url
        assertEquals(a.url, Settings(preferences.context()).lastChannelUrl)
        assertEquals(0L, settings.lastLivePlaylistId)
        assertNull(settings.previousLiveChannel(b))
        assertFalse(preferences.preferences.all.keys.any { it.startsWith("live_recall_") })
    }

    /** Real Settings code with retained preferences; no Android device or real app data is involved. */
    private class Preferences {
        private val values = mutableMapOf<String, Any>()
        val committed = mutableListOf<Set<String>>()
        var applies = 0
        var failNextCommit = false
        var failedCommits = 0
        val preferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { proxy, method, arguments ->
            val args = arguments.orEmpty()
            when (method.name) {
                "getAll" -> values.toMap()
                "contains" -> values.containsKey(args[0] as String)
                "getBoolean", "getInt", "getLong", "getFloat", "getString", "getStringSet" -> values[args[0] as String] ?: args[1]
                "edit" -> editor()
                "registerOnSharedPreferenceChangeListener", "unregisterOnSharedPreferenceChangeListener" -> null
                "toString" -> "Isolated recall preferences"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args[0]
                else -> error("Unsupported preferences operation: ${method.name}")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val pending = mutableMapOf<String, Any?>()
            return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, arguments ->
                val args = arguments.orEmpty()
                when (method.name) {
                    "putBoolean", "putInt", "putLong", "putFloat", "putString", "putStringSet" -> {
                        pending[args[0] as String] = args[1]; proxy
                    }
                    "remove" -> { pending[args[0] as String] = null; proxy }
                    "commit", "apply" -> {
                        pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        if (method.name == "commit") {
                            committed.add(pending.keys.toSet())
                            if (failNextCommit) { failNextCommit = false; failedCommits++; false } else true
                        } else { applies++; null }
                    }
                    "toString" -> "Isolated recall editor"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args[0]
                    else -> error("Unsupported editor operation: ${method.name}")
                }
            } as SharedPreferences.Editor
        }

        fun context() = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
    }
}
