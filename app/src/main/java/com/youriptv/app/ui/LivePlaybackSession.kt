package com.youriptv.app.ui

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.youriptv.app.YourIptvApp
import com.youriptv.app.data.ConnectionLimit
import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SLOW_PREVIEW_MESSAGE =
    "Preview is still loading. Choose another channel or select again for full screen."

/**
 * One live player is transferred between the TV list, guide, and full-screen player.
 * The player is released when none of those screens remains started.
 */
@OptIn(UnstableApi::class)
class LivePlaybackSession(private val app: YourIptvApp) {
    private val handler = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val owners = HashSet<Any>()
    private val observers = LinkedHashSet<() -> Unit>()
    private val streamMemory = LiveStreamMemory()
    private var metadataRefreshGeneration = 0L
    private var target: PlayerView? = null
    private var fullScreen = false
    private var playerPlaylistId: Long? = null
    private var authorizationStamp = app.settings.restrictionStamp()
    private var authorizedGroup: String? = null
    private var retries = 0
    var recoveryMessage: String? = null
        private set
    var recoveryFailed = false
        private set
    val hasPendingRestart get() = bufferingRecovery.hasPendingRestart
    private val bufferingRecovery = LiveBufferingRecovery(
        postDelayed = { task, delay -> handler.postDelayed(task, delay) },
        remove = { task -> handler.removeCallbacks(task) },
        onRestart = { attempt ->
            val item = current
            val p = player
            if (item != null && p != null && canRestart(p, item)) {
                recoveryMessage = if (attempt <= LiveBufferingRecovery.MAX_RESTARTS)
                    "Live stream interrupted. Reconnecting ($attempt/${LiveBufferingRecovery.MAX_RESTARTS})..."
                else "Live stream still interrupted. Reconnecting (attempt $attempt)..."
                recoveryFailed = false
                status = recoveryMessage.orEmpty()
                android.util.Log.w("YourIPTV-Recovery", "Reopening live source, attempt $attempt")
                notifyObservers()
                PlaybackFactory.restartLive(p, item)
            } else bufferingRecoveryReset()
        },
        onExhausted = {
            player?.stop()
            loadingHint.reset()
            recoveryFailed = true
            recoveryMessage = "The live stream is not responding. Trying again in ${LiveBufferingRecovery.SLOW_RETRY_MS / 1000} seconds..." +
                if (fullScreen) "\n\nOK: retry now   Change channel or press BACK to leave." else ""
            status = recoveryMessage.orEmpty()
            android.util.Log.w("YourIPTV-Recovery", "Quick live recovery failed; retrying every ${LiveBufferingRecovery.SLOW_RETRY_MS / 1000} s")
            notifyObservers()
        },
        onStalled = {
            android.util.Log.w("YourIPTV-Recovery", "Live stream buffered for ${LiveBufferingRecovery.BUFFERING_TIMEOUT_MS / 1000} s")
        },
    )
    private val loadingHint = PreviewLoadingHint(
        postDelayed = { task, delay -> handler.postDelayed(task, delay) },
        remove = { task -> handler.removeCallbacks(task) },
    ) {
        if (!fullScreen && current != null && player?.playbackState == Player.STATE_BUFFERING) {
            status = SLOW_PREVIEW_MESSAGE
            notifyObservers()
        }
    }

    var player: ExoPlayer? = null
        private set
    var audioDelay = AudioDelayProcessor()
        private set
    var userAgent = ""
        private set
    var current: MediaItem? = null
        private set
    var queue: List<MediaItem> = emptyList()
        private set
    var status = "Select a channel to preview."
        private set

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (current == null || player !== this@LivePlaybackSession.player) return
            bufferingRecovery.update(
                buffering = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady,
                playing = player.isPlaying,
                playWhenReady = player.playWhenReady,
            )
            if (player.isPlaying && recoveryMessage != null) {
                recoveryMessage = null
                recoveryFailed = false
                status = ""
                notifyObservers()
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED && current != null) android.util.Log.w("YourIPTV-Recovery", "Live stream ended")
            if (fullScreen || current == null) return
            status = when (state) {
                Player.STATE_BUFFERING -> loadingPreviewStatus()
                Player.STATE_READY -> { loadingHint.reset(); retries = 0; "" }
                Player.STATE_ENDED -> { loadingHint.reset(); retryPreview("Preview ended"); return }
                else -> { loadingHint.reset(); status }
            }
            notifyObservers()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (current != null) android.util.Log.w("YourIPTV-Recovery", "Live playback error ${error.errorCodeName}")
            if (fullScreen || current == null) return
            retryPreview("Preview unavailable (${error.errorCodeName})")
        }
    }

    private fun loadingPreviewStatus(): String {
        loadingHint.start()
        return if (loadingHint.isSlow) SLOW_PREVIEW_MESSAGE else "Loading preview..."
    }

    private fun retryPreview(reason: String) {
        loadingHint.reset()
        val p = player ?: return
        val item = current ?: return
        if (hasPendingRestart || recoveryFailed) return
        // The shared coordinator limits quick reopens and then keeps retrying slowly, so the preview never stays stuck.
        if (retries < 2) retries++
        status = if (retryAutomatically(p, item, 1500L * retries)) "$reason. Reconnecting..."
        else "$reason. Choose another channel or open full screen to retry."
        notifyObservers()
    }

    fun retryAutomatically(p: ExoPlayer, item: MediaItem, delayMs: Long): Boolean {
        val fastEligible = LiveCleanEndRecovery.eligible(item, fullScreen = fullScreen,
            ended = p.playbackState == Player.STATE_ENDED, hasError = p.playerError != null,
            streamUrl = p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty())
        val selectedDelay = bufferingRecovery.cleanEndDelayMs(delayMs, fastEligible)
        return canRestart(p, item) && bufferingRecovery.scheduleRestart(selectedDelay)
    }

    private fun canRestart(p: ExoPlayer, item: MediaItem): Boolean =
        player === p && p.playWhenReady && owners.isNotEmpty() && isCurrentAuthorized(item) &&
            !Scheduler.recordingUsesOnlyConnection(item.playlistId)

    private val restrictionListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.post {
            val stamp = app.settings.restrictionStamp()
            if (stamp != authorizationStamp) {
                authorizationStamp = stamp
                authorizedGroup = null
                val item = current
                if (item != null && app.settings.isGroupLocked(item.group)) {
                    bufferingRecoveryReset()
                    loadingHint.reset()
                    player?.stop()
                    player?.clearMediaItems()
                    current = null
                    queue = emptyList()
                    status = "This channel is locked. Select it to enter the parental PIN."
                }
                notifyObservers()
            }
        }
    }

    init {
        app.settings.addListener(restrictionListener)
    }

    fun ownerStarted(owner: Any) {
        owners.add(owner)
    }

    fun ownerStopped(owner: Any) {
        owners.remove(owner)
        if (owners.isEmpty()) stop()
    }

    fun observe(observer: () -> Unit) {
        observers.add(observer)
    }

    fun removeObserver(observer: () -> Unit) {
        observers.remove(observer)
    }

    /** Metadata-only publication: never reprepare a stream because its catalog changed. */
    fun onCatalogCommitted(playlistId: Long) {
        val item = current?.takeIf { it.playlistId == playlistId } ?: return
        val generation = ++metadataRefreshGeneration
        var snapshot = item
        var snapshotQueue = queue
        io.launch {
          while (true) {
            val fresh = runCatching { app.repo.itemsByUrls(playlistId, snapshotQueue.map { it.url } + snapshot.url) }
                .getOrElse { return@launch }
            val retry = withContext(Dispatchers.Main.immediate) {
                val playing = current
                if (generation != metadataRefreshGeneration || playing?.playlistId != playlistId)
                    return@withContext false
                // Channel changes during the read must revalidate the NEW current item,
                // rather than consume this catalog notification for the old channel.
                if (playing.url != snapshot.url || queue !== snapshotQueue) {
                    snapshot = playing
                    snapshotQueue = queue
                    return@withContext true
                }
                val updated = fresh[playing.url]
                if (updated != null && (app.settings.isGroupHidden(updated.group) || !isAuthorized(updated))) {
                    bufferingRecoveryReset()
                    loadingHint.reset()
                    player?.stop()
                    player?.clearMediaItems()
                    current = null
                    queue = emptyList()
                    authorizedGroup = null
                    status = "This channel is restricted. Select it to enter the parental PIN."
                    notifyObservers()
                    return@withContext false
                }
                // A removed provider row does not force an already-authorized live stream
                // to reconnect. Future selection uses the newly committed catalog.
                if (updated != null) current = updated
                queue = queue.mapNotNull { fresh[it.url] }.let { rows ->
                    val tuned = current ?: return@let rows
                    if (rows.any { it.url == tuned.url }) rows else listOf(tuned) + rows
                }
                notifyObservers()
                false
            }
            if (!retry) break
          }
        }
    }

    fun attachPreview(view: PlayerView) = attach(view, false)

    fun attachFullscreen(view: PlayerView) = attach(view, true)

    private fun attach(view: PlayerView, isFullscreen: Boolean) {
        fullScreen = isFullscreen
        if (isFullscreen) {
            loadingHint.reset()
        }
        val old = target
        target = view
        val p = player
        if (p != null && old !== view) PlayerView.switchTargetView(p, old, view)
        else if (p == null) view.player = null
        if (!isFullscreen && p != null && current != null) {
            status = when {
                p.playerError != null -> "Preview unavailable. Select the channel again to open the player."
                p.playbackState == Player.STATE_READY -> ""
                p.playbackState == Player.STATE_BUFFERING -> loadingPreviewStatus()
                else -> status
            }
        }
        notifyObservers()
    }

    fun detach(view: PlayerView) {
        if (target !== view) return
        view.player = null
        target = null
        fullScreen = false
    }

    fun owns(p: ExoPlayer) = player === p

    /** Revalidate the last tuned channel even after leaving TV released its player. */
    fun rememberedStream(): MediaItem? {
        val key = streamMemory.key ?: return null
        val fresh = streamMemory.resolve(app.repo.playlist(key.playlistId), app.repo.itemByUrl(key.playlistId, key.url))
        val playing = current
        if (playing?.playlistId == key.playlistId && playing.url == key.url &&
            (fresh == null || fresh.group != playing.group || !isCurrentAuthorized(fresh))) {
            // A provider refresh can change a category without changing the parental preference stamp.
            // Stop stale playback before any PIN prompt; cancelling must not leave a restricted stream playing.
            stop()
        }
        return fresh
    }

    fun rememberedQueue(item: MediaItem): List<MediaItem> = streamMemory.queue(
        item, app.repo.items(item.playlistId, ItemKind.LIVE, null).filter { !app.settings.isGroupHidden(it.group) },
    )

    fun obtain(item: MediaItem): ExoPlayer {
        require(item.kind == ItemKind.LIVE && !item.isCatchup)
        val existing = player
        if (existing != null && playerPlaylistId == item.playlistId) return existing
        stop()
        audioDelay = AudioDelayProcessor()
        val created = PlaybackFactory.create(app, item, audioDelay)
        player = created.player
        userAgent = created.userAgent
        playerPlaylistId = item.playlistId
        created.player.addListener(playerListener)
        target?.player = created.player
        return created.player
    }

    fun isCurrentAuthorized(item: MediaItem): Boolean {
        val playing = current ?: return false
        return playing.playlistId == item.playlistId && playing.url == item.url &&
            player?.currentMediaItem?.mediaId == item.url && isAuthorized(item)
    }

    fun unlockedGroup(item: MediaItem): String? =
        item.group.takeIf { app.settings.isGroupLocked(it) && isAuthorized(item) }

    private fun isAuthorized(item: MediaItem): Boolean = PreviewSelection.isAuthorized(
        app.settings.isGroupLocked(item.group), item.group, authorizedGroup, authorizationStamp, app.settings.restrictionStamp(),
    )

    fun select(activity: AppCompatActivity, item: MediaItem, items: List<MediaItem>, openFullscreen: () -> Unit) {
        require(item.kind == ItemKind.LIVE && !item.isCatchup)
        // A list can remain visible during publication. Never authorize a tune using
        // its old category; this indexed lookup reads the committed catalog.
        val selected = app.repo.itemByUrl(item.playlistId, item.url)
        if (selected != null && current?.let { it.playlistId == selected.playlistId && it.url == selected.url } == true &&
            (app.settings.isGroupHidden(selected.group) || !isAuthorized(selected))) {
            // Do not leave an old authorized picture running behind a new PIN prompt.
            bufferingRecoveryReset()
            loadingHint.reset()
            player?.stop()
            player?.clearMediaItems()
            current = null
            queue = emptyList()
            authorizedGroup = null
            status = "This channel is restricted. Select it to enter the parental PIN."
            notifyObservers()
        }
        if (selected == null || app.settings.isGroupHidden(selected.group)) {
            Dialogs.toast(activity, "This channel is no longer available in this list.")
            return
        }
        if (Scheduler.recordingUsesOnlyConnection(item.playlistId)) {
            Dialogs.toast(activity, "This provider's only connection is being used by a recording.")
            return
        }
        val currentKey = current?.let { LiveChannelKey(it.playlistId, it.url) }
        val selectedKey = LiveChannelKey(item.playlistId, item.url)
        if (PreviewSelection.opensFullscreen(currentKey, selectedKey, isCurrentAuthorized(selected), player != null)) {
            queue = liveQueue(selected, items)
            openFullscreen()
            return
        }
        val stamp = app.settings.restrictionStamp()
        val start = {
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                val latest = app.repo.itemByUrl(selected.playlistId, selected.url)
                if (latest != null && (latest.group != selected.group || stamp != app.settings.restrictionStamp()))
                    select(activity, latest, items, openFullscreen)
                else if (latest != null && !app.settings.isGroupHidden(latest.group))
                    tune(latest, items, if (app.settings.isGroupLocked(latest.group)) latest.group else null)
            }
        }
        if (app.settings.isGroupLocked(selected.group)) Dialogs.requirePin(activity, "\"${selected.group}\" is locked") { start() }
        else start()
    }

    private fun tune(item: MediaItem, items: List<MediaItem>, unlockedGroup: String?) {
        val p = obtain(item)
        bufferingRecoveryReset()
        loadingHint.reset()
        retries = 0
        current = item
        queue = liveQueue(item, items)
        streamMemory.remember(item, queue, app.repo.playlist(item.playlistId))
        authorizationStamp = app.settings.restrictionStamp()
        authorizedGroup = unlockedGroup
        status = "Loading preview..."
        p.stop()
        p.clearMediaItems()
        p.setMediaItem(PlaybackFactory.mediaItem(item))
        p.prepare()
        p.playWhenReady = true
        app.settings.rememberLiveChannel(item, app.repo.playlist(item.playlistId)?.let(app.repo::sourceIdentity).orEmpty())
        io.launch { app.repo.recordHistory(item) }
        notifyObservers()
    }

    private fun liveQueue(item: MediaItem, items: List<MediaItem>): List<MediaItem> {
        val live = items.filter { it.kind == ItemKind.LIVE && !it.isCatchup }.map {
            if (it.playlistId == item.playlistId && it.url == item.url) item else it
        }
        return if (live.any { it.playlistId == item.playlistId && it.url == item.url }) live else listOf(item)
    }

    fun noteFullscreenItem(item: MediaItem, items: List<MediaItem>, unlockedGroups: Set<String>, stamp: Int) {
        if (current?.url != item.url || current?.playlistId != item.playlistId) bufferingRecoveryReset()
        current = item
        queue = items
        streamMemory.remember(item, queue, app.repo.playlist(item.playlistId))
        authorizationStamp = stamp
        authorizedGroup = item.group.takeIf {
            app.settings.isGroupLocked(it) && stamp == app.settings.restrictionStamp() && it in unlockedGroups
        }
        notifyObservers()
    }

    fun stopForRecording(playlistId: Long): Boolean {
        val item = current ?: return false
        val playingPlaylist = app.repo.playlist(item.playlistId) ?: return false
        val recordingPlaylist = app.repo.playlist(playlistId) ?: return false
        if (!ConnectionLimit.sameAccount(playingPlaylist, recordingPlaylist)) return false
        stop()
        status = "Preview stopped while recording uses this provider's only connection."
        notifyObservers()
        return true
    }

    fun stop() {
        bufferingRecoveryReset()
        loadingHint.reset()
        target?.player = null
        player?.removeListener(playerListener)
        player?.release()
        player = null
        playerPlaylistId = null
        current = null
        queue = emptyList()
        authorizedGroup = null
        authorizationStamp = app.settings.restrictionStamp()
        status = "Select a channel to preview."
        retries = 0
        notifyObservers()
    }

    private fun notifyObservers() {
        observers.toList().forEach { it() }
    }

    fun resetRecovery() = bufferingRecoveryReset()

    private fun bufferingRecoveryReset() {
        bufferingRecovery.reset()
        recoveryMessage = null
        recoveryFailed = false
    }
}
