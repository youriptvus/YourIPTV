package com.youriptv.app.refresh

import com.youriptv.app.data.Playlist
import com.youriptv.app.data.SourceType
import com.youriptv.app.data.XtreamUrls

/** A selected guide address is independent; an inferred XMLTV address uses the rejected account. */
internal object ProviderGuideEligibility {
    const val BLOCKED_MESSAGE = "Guide update was skipped because the provider login needs attention. Correct the login details and update the playlist first."

    fun dependsOnAccount(p: Playlist): Boolean = p.epgUrl.isBlank() &&
        (p.type == SourceType.XTREAM || XtreamUrls.parseLogin(p.url) != null)

    fun blocked(p: Playlist): Boolean = dependsOnAccount(p) && RefreshFailure.persistedAccountFailure(p.lastRefreshError)

    /** Beginning/retrying a request does not prove that a previously rejected account now works. */
    fun catalogErrorAfterAttempt(previousError: String, attemptedError: String): String =
        if (RefreshFailure.persistedAccountFailure(previousError) && !RefreshFailure.persistedAccountFailure(attemptedError)) previousError
        else attemptedError

    /** A stale account failure must not bind corrected credentials; metadata-only edits do not reset it. */
    fun catalogErrorAfterEdit(previous: Playlist, edited: Playlist): String {
        val accountChanged = previous.type != edited.type || previous.url != edited.url ||
            previous.username != edited.username || previous.password != edited.password || previous.userAgent != edited.userAgent
        return if (accountChanged && RefreshFailure.persistedAccountFailure(previous.lastRefreshError)) ""
            else previous.lastRefreshError
    }
}
