package com.youriptv.app.ui

/**
 * Identity and refresh state for one editor instance. No credentials or authorization are stored here.
 *
 * A newly added playlist stays an adding visit after its first failed load, but every retry must
 * update that same saved row. The caller must still authorize the visit and check that a bound row
 * exists before writing; a missing row must never turn back into an insert.
 */
internal class PlaylistEditorSaveState(originalPlaylistId: Long = 0L) {
    init { require(originalPlaylistId >= 0L) }

    val isAdding: Boolean = originalPlaylistId == 0L
    var targetId: Long = originalPlaylistId
        private set
    var refreshPending: Boolean = false
        private set

    fun canSaveTarget(targetExists: Boolean): Boolean = targetId == 0L || targetExists

    fun shouldRefresh(
        sourceChanged: Boolean,
        guideChanged: Boolean,
        hasLoadedCatalog: Boolean,
        previousLoadFailed: Boolean = false,
    ): Boolean = targetId == 0L || refreshPending || sourceChanged || guideChanged ||
        !hasLoadedCatalog || previousLoadFailed

    /** Bind only the ID returned by a successful save, before starting a possibly failing load. */
    fun saved(id: Long, refreshRequired: Boolean): Boolean {
        if (id <= 0L || (targetId != 0L && targetId != id)) return false
        targetId = id
        refreshPending = refreshPending || refreshRequired
        return true
    }

    /** A stale completion for another row must not make a failed connection look loaded. */
    fun refreshSucceeded(id: Long): Boolean {
        if (id <= 0L || targetId != id) return false
        refreshPending = false
        return true
    }
}
