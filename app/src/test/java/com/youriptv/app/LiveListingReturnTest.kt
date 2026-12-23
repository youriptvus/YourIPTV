package com.youriptv.app

import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import com.youriptv.app.data.Playlist
import com.youriptv.app.data.SourceType
import com.youriptv.app.ui.LiveCategoryFocus
import com.youriptv.app.ui.LiveListingReturn
import com.youriptv.app.ui.LiveStreamMemory
import org.junit.Assert.*
import org.junit.Test

class LiveListingReturnTest {
    private val first = MediaItem(playlistId = 7, kind = ItemKind.LIVE, name = "First", group = "News", url = "first")
    private val playing = first.copy(name = "Playing", url = "playing")
    private val focused = first.copy(name = "Focused", url = "focused")
    private val source = Playlist(id = 7, name = "Provider", type = SourceType.XTREAM, url = "https://provider.test")
    private val saved = LiveListingReturn(7, "account-identity", "group:News", focused.url)

    @Test fun categoryAndChannelReorderingPreserveTheirIdentitiesRatherThanOldPositions() {
        assertEquals(2, saved.categoryIndex(listOf("special:all", "group:Sports", "group:News")))
        assertEquals(0, saved.categoryIndex(listOf("group:News", "special:all")))
        assertEquals(2, LiveListingReturn.focusedIndex(listOf(first, playing, focused.copy(id = 900)), 7, saved.focusedUrl!!))
        assertEquals(0, LiveListingReturn.focusedIndex(listOf(focused.copy(name = "Fresh label"), first), 7, saved.focusedUrl))
    }

    @Test fun removedOrHiddenCategoriesDoNotReuseAnUnrelatedCategoryAtTheOldIndex() {
        assertEquals(-1, saved.categoryIndex(listOf("special:all", "group:Sports")))
        assertEquals(-1, saved.categoryIndex(emptyList()))
        val favorites = saved.copy(categoryKey = "special:favorites")
        assertEquals(0, favorites.categoryIndex(listOf("special:favorites", "special:all", "group:News")))
    }

    @Test fun missingOrHiddenFocusedChannelsFallBackWithoutSubstitutingAnotherSourceOrFiniteItem() {
        assertEquals(-1, LiveListingReturn.focusedIndex(listOf(first, playing), 7, focused.url))
        for (item in listOf(focused.copy(playlistId = 8), focused.copy(kind = ItemKind.MOVIE),
            focused.copy(isCatchup = true), focused.copy(isLocal = true))) {
            assertEquals(-1, LiveListingReturn.focusedIndex(listOf(item), 7, focused.url))
        }
    }

    @Test fun aNewPlaylistOrChangedAccountCannotRestoreOldBrowsingState() {
        assertTrue(saved.matches(7, "account-identity"))
        assertFalse(saved.matches(8, "account-identity"))
        assertFalse(saved.matches(7, "changed-account"))
        assertFalse(saved.matches(7, ""))
        assertFalse(saved.copy(playlistId = 0).matches(0, "account-identity"))
        assertFalse(saved.copy(sourceIdentity = "").matches(7, ""))
    }

    @Test fun focusedChannelAndPreviewRemainIndependentAndThePreviewQueueUsesFreshRows() {
        val preview = LiveStreamMemory()
        preview.remember(playing, listOf(first, playing, focused), source)
        val freshPlaying = playing.copy(id = 800, name = "Fresh playing label")
        assertEquals(2, LiveListingReturn.focusedIndex(listOf(first, freshPlaying, focused), 7, saved.focusedUrl!!))
        assertEquals(freshPlaying, preview.resolve(source.copy(lastUpdated = 123), freshPlaying))
        // A refreshed database may reorder rows or remove one. Retain the tuned queue's surviving order.
        assertEquals(listOf(first, freshPlaying), preview.queue(freshPlaying, listOf(freshPlaying, first)))
        assertNotEquals(saved.focusedUrl, preview.key?.url)
    }

    @Test fun changedOrDeletedSourcesAndRemovedPreviewChannelsCannotResumeOldCredentials() {
        for ((newSource, item) in listOf(source.copy(password = "changed") to playing,
            source.copy(url = "https://other.test") to playing, null to playing, source to null)) {
            val preview = LiveStreamMemory()
            preview.remember(playing, listOf(first, playing), source)
            assertNull(preview.resolve(newSource, item))
            assertNull(preview.key)
        }
    }

    @Test fun unfocusedReturnEntersTheRememberedCategoryInsteadOfFirstFavorites() {
        val categories = listOf("special:favorites", "special:all", "group:News", "group:Sports")
        assertEquals(2, saved.unfocusedCategoryIndex(categories, hasKeyboardFocus = false))
        // Actual user focus owns navigation, even when it is a different category.
        assertEquals(-1, saved.unfocusedCategoryIndex(categories, hasKeyboardFocus = true))
        assertEquals(-1, saved.unfocusedCategoryIndex(listOf("special:favorites", "special:all"), false))
    }

    @Test fun deferredCategoryFocusWaitsForTheReboundTargetAndConfirmsActualFocus() {
        val focus = LiveCategoryFocus("group:News", input = 12, navigation = 4)
        val categories = listOf("special:favorites", "special:all", "group:News")
        // The restored category list is committed, but an old/fallback row still owns the recycled holder.
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, true, true, "special:favorites", false))
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, false, true, "group:News", false))
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, true, false, "group:News", false))
        assertEquals(LiveCategoryFocus.Step.FOCUS,
            focus.step(categories, 12, 4, true, true, "group:News", false))
        assertEquals(LiveCategoryFocus.Step.COMPLETE,
            focus.step(categories, 12, 4, true, true, "group:News", true))
    }

    @Test fun lateCategoryFocusCannotOverrideNewInputOrSelection() {
        val focus = LiveCategoryFocus("group:News", input = 12, navigation = 4)
        val categories = listOf("special:favorites", "group:News")
        assertEquals(LiveCategoryFocus.Step.CANCEL,
            focus.step(categories, 13, 4, true, true, "group:News", false))
        assertEquals(LiveCategoryFocus.Step.CANCEL,
            focus.step(categories, 12, 5, true, true, "group:News", false))
    }

    @Test fun deferredCategoryFocusCancelsWhenTheTargetCategoryDisappears() {
        val focus = LiveCategoryFocus("group:News", input = 12, navigation = 4)
        assertEquals(LiveCategoryFocus.Step.CANCEL,
            focus.step(listOf("special:favorites", "group:Sports"), 12, 4, false, false, null, false))
    }

    @Test fun touchModeReturnFocusesItsOwnedCategoryBeforeRemoteDefaultFocus() {
        val focus = LiveCategoryFocus("group:News", input = 12, navigation = 4)
        val categories = listOf("special:favorites", "special:all", "group:News")
        // Android's first remote key may focus Favorites before Activity dispatch if touch mode remains.
        // Leave touch mode only on the correctly rebound return target, before that key is needed.
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, true, true, "special:favorites", false, touchMode = true))
        assertEquals(LiveCategoryFocus.Step.FOCUS_FROM_TOUCH,
            focus.step(categories, 12, 4, true, true, "group:News", false, touchMode = true))
        assertEquals(LiveCategoryFocus.Step.COMPLETE,
            focus.step(categories, 12, 4, true, true, "group:News", true, touchMode = false))
    }

    @Test fun touchModeRecoveryStillWaitsForReadinessAndYieldsToNewNavigation() {
        val focus = LiveCategoryFocus("group:News", input = 12, navigation = 4)
        val categories = listOf("special:favorites", "group:News")
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, false, true, "group:News", false, touchMode = true))
        assertEquals(LiveCategoryFocus.Step.WAIT,
            focus.step(categories, 12, 4, true, false, "group:News", false, touchMode = true))
        assertEquals(LiveCategoryFocus.Step.CANCEL,
            focus.step(categories, 13, 4, true, true, "group:News", false, touchMode = true))
        assertEquals(LiveCategoryFocus.Step.CANCEL,
            focus.step(categories, 12, 5, true, true, "group:News", false, touchMode = true))
    }
}
