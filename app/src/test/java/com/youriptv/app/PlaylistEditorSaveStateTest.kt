package com.youriptv.app

import com.youriptv.app.ui.PlaylistEditorSaveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditorSaveStateTest {
    @Test fun firstSaveLoadsANewConnectionEvenIfTheCallerReportsNoChanges() {
        val state = PlaylistEditorSaveState()
        assertTrue(state.isAdding)
        assertEquals(0L, state.targetId)
        assertTrue(state.canSaveTarget(targetExists = false))
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = false))
    }

    @Test fun failedNewLoginRetriesTheSameRowWithoutLosingTheAddingShortcut() {
        val state = PlaylistEditorSaveState()
        assertTrue(state.saved(7L, refreshRequired = true))
        // A failed load has no success callback. Pressing Save again with unchanged fields must retry.
        assertTrue(state.refreshPending)
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = false))
        assertEquals(7L, state.targetId)
        assertTrue(state.saved(7L, refreshRequired = true))
        assertTrue(state.isAdding)
        assertEquals(7L, state.targetId)
    }

    @Test fun correctingCredentialsAfterARejectedNewLoginKeepsTheSameSavedRow() {
        val state = PlaylistEditorSaveState()
        assertTrue(state.saved(11L, refreshRequired = true))
        assertTrue(state.shouldRefresh(true, false, hasLoadedCatalog = false))
        assertTrue(state.saved(11L, refreshRequired = true))
        assertTrue(state.refreshSucceeded(11L))
        assertFalse(state.refreshPending)
        assertEquals(11L, state.targetId)
    }

    @Test fun deletionOfAFailedNewEntryDoesNotPermitRecreationOrAnotherInsert() {
        val state = PlaylistEditorSaveState()
        assertTrue(state.saved(12L, refreshRequired = true))
        assertFalse(state.canSaveTarget(targetExists = false))
        assertFalse(state.saved(13L, refreshRequired = true))
        assertEquals(12L, state.targetId)
        assertTrue(state.refreshPending)
    }

    @Test fun deletionOfAnExistingEditedEntryDoesNotTurnItIntoANewConnection() {
        val state = PlaylistEditorSaveState(20L)
        assertFalse(state.isAdding)
        assertFalse(state.canSaveTarget(targetExists = false))
        assertFalse(state.saved(21L, refreshRequired = true))
        assertEquals(20L, state.targetId)
    }

    @Test fun unchangedLoadedExistingEntryCanSaveMetadataWithoutANetworkRefresh() {
        val state = PlaylistEditorSaveState(30L)
        assertTrue(state.canSaveTarget(targetExists = true))
        assertFalse(state.shouldRefresh(false, false, hasLoadedCatalog = true))
        assertTrue(state.saved(30L, refreshRequired = false))
        assertFalse(state.refreshPending)
        assertFalse(state.isAdding)
    }

    @Test fun anExistingLoadedEntryWithASavedLoadErrorMustRetry() {
        val state = PlaylistEditorSaveState(31L)
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = true, previousLoadFailed = true))
        assertTrue(state.saved(31L, refreshRequired = true))
        // The old usable catalog does not prove that this attempted connection succeeded.
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = true))
    }

    @Test fun anExistingEntryThatHasNeverLoadedDoesNotSilentlyCloseOnUnchangedSave() {
        val state = PlaylistEditorSaveState(32L)
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = false))
    }

    @Test fun changedSourceOrGuideRequiresRefreshEvenWhenTheOldCatalogIsUsable() {
        val state = PlaylistEditorSaveState(33L)
        assertTrue(state.shouldRefresh(true, false, hasLoadedCatalog = true))
        assertTrue(state.shouldRefresh(false, true, hasLoadedCatalog = true))
    }

    @Test fun savingAgainCannotEraseThePendingRefreshFromAFailedAttempt() {
        val state = PlaylistEditorSaveState(34L)
        assertTrue(state.saved(34L, refreshRequired = true))
        assertTrue(state.saved(34L, refreshRequired = false))
        assertTrue(state.refreshPending)
    }

    @Test fun onlySuccessfulRefreshOfTheBoundRowEndsThePendingAttempt() {
        val state = PlaylistEditorSaveState(35L)
        assertTrue(state.saved(35L, refreshRequired = true))
        assertFalse(state.refreshSucceeded(36L))
        assertFalse(state.refreshSucceeded(0L))
        assertTrue(state.refreshPending)
        assertTrue(state.refreshSucceeded(35L))
        assertFalse(state.refreshPending)
        assertFalse(state.shouldRefresh(false, false, hasLoadedCatalog = true))
    }

    @Test fun unsuccessfulSavesDoNotBindAnInvalidIdOrEnableANoRefreshShortcut() {
        val state = PlaylistEditorSaveState()
        assertFalse(state.saved(0L, refreshRequired = true))
        assertFalse(state.saved(-1L, refreshRequired = true))
        assertEquals(0L, state.targetId)
        assertFalse(state.refreshPending)
        assertTrue(state.shouldRefresh(false, false, hasLoadedCatalog = true))
    }

    @Test fun aNewEditorInstanceDoesNotInheritAnotherVisitsPendingRow() {
        val abandoned = PlaylistEditorSaveState()
        assertTrue(abandoned.saved(44L, refreshRequired = true))
        val fresh = PlaylistEditorSaveState()
        assertEquals(0L, fresh.targetId)
        assertFalse(fresh.refreshPending)
        assertTrue(fresh.isAdding)
    }
}
