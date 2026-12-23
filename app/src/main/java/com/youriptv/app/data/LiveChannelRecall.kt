package com.youriptv.app.data

/** Device-local source provenance; catalog row IDs may change after a refresh. */
data class LiveChannelReference(val playlistId: Long, val url: String, val sourceIdentity: String)

/** The last two distinct live channels, independent of the fullscreen player or its queue. */
object LiveChannelRecall {
    internal val preferenceLock = Any()

    data class State(val current: LiveChannelReference? = null, val previous: LiveChannelReference? = null)

    fun isLiveChannel(item: MediaItem): Boolean = item.kind == ItemKind.LIVE && !item.isCatchup &&
        !item.isLocal && item.playlistId > 0 && item.url.isNotBlank()

    private fun valid(value: LiveChannelReference?): LiveChannelReference? = value?.takeIf {
        it.playlistId > 0 && it.url.isNotBlank() && it.sourceIdentity.isNotBlank()
    }

    private fun sameChannel(a: LiveChannelReference?, b: LiveChannelReference): Boolean =
        a != null && a.playlistId == b.playlistId && a.url == b.url

    fun remember(state: State, item: MediaItem, sourceIdentity: String): State {
        if (!isLiveChannel(item)) return state
        // An unverified legacy caller can still remember its startup URL, but cannot retain a
        // trusted previous-channel pair spanning an unknown source/account change.
        if (sourceIdentity.isBlank()) return State()
        val incoming = LiveChannelReference(item.playlistId, item.url, sourceIdentity)
        fun retained(value: LiveChannelReference?): LiveChannelReference? = valid(value)?.takeUnless {
            it.playlistId == incoming.playlistId && it.sourceIdentity != incoming.sourceIdentity
        }
        val current = retained(state.current)
        val previous = retained(state.previous)?.takeUnless { sameChannel(it, incoming) }
        // Preview-to-fullscreen handoffs, reconnects and repeated taps are the same viewing.
        if (sameChannel(state.current, incoming)) return State(incoming, previous)
        return State(incoming, current?.takeUnless { sameChannel(it, incoming) } ?: previous)
    }

    fun previous(state: State, current: MediaItem): LiveChannelReference? {
        if (!isLiveChannel(current)) return null
        val active = valid(state.current) ?: return null
        if (active.playlistId != current.playlistId || active.url != current.url) return null
        return valid(state.previous)?.takeUnless { sameChannel(it, active) }
    }

    fun forgetPlaylist(state: State, playlistId: Long): State = State(
        valid(state.current)?.takeUnless { it.playlistId == playlistId },
        valid(state.previous)?.takeUnless { it.playlistId == playlistId },
    )

    /** Re-resolve the saved reference against today's source and catalog before normal PIN checks. */
    fun resolve(reference: LiveChannelReference, currentSourceIdentity: String, item: MediaItem?): MediaItem? {
        if (valid(reference) == null || currentSourceIdentity.isBlank() ||
            reference.sourceIdentity != currentSourceIdentity || item == null || !isLiveChannel(item)) return null
        return item.takeIf { it.playlistId == reference.playlistId && it.url == reference.url }
    }
}
