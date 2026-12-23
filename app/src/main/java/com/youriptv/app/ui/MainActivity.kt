package com.youriptv.app.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import android.transition.ChangeBounds
import android.transition.TransitionManager
import androidx.core.view.doOnNextLayout
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.youriptv.app.R
import com.youriptv.app.SigningStatus
import com.youriptv.app.YourIptvApp
import com.youriptv.app.data.GroupInfo
import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import com.youriptv.app.data.PinKind
import com.youriptv.app.data.Playlist
import com.youriptv.app.data.Recorder
import com.youriptv.app.data.Recording
import com.youriptv.app.data.RecordingStatus
import com.youriptv.app.data.Reminder
import com.youriptv.app.data.SeriesNames
import com.youriptv.app.data.SourceType
import com.youriptv.app.refresh.RefreshGeneration
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

class MainActivity : RemoteActivity() {

    enum class Section(val label: String) {
        SEARCH("Search"), TV("TV"), MOVIES("Movies"), SHOWS("Shows"),
        FAVORITES("Favorites"), HISTORY("History"), RECORDINGS("Recordings"), PLAYLISTS("Playlists"),
        SETTINGS("Settings"), ADMIN("Unlock Settings"), ABOUT("About"),
    }

    private data class GroupEntry(val info: GroupInfo, val special: String? = null)

    /**
     * Live TV on a TV screen slides between three levels: MENU (rail, categories and guide side by side),
     * CATEGORIES (rail folded away, the guide follows the focused category) and GUIDE (the guide fills the screen).
     * BACK climbs GUIDE -> CATEGORIES -> MENU. Other sections always use MENU.
     */
    enum class LiveLevel { MENU, CATEGORIES, GUIDE }

    private val app get() = YourIptvApp.instance
    private var playlist: Playlist? = null
    private var section = Section.TV
    private var groupEntries: List<GroupEntry> = emptyList()
    private var selectedGroup = 0
    private var loadJob: Job? = null
    private var listLoadGeneration = 0L
    private var groupSelectionGeneration = 0L
    private var searchJob: Job? = null
    private val observedRefreshGenerations = HashMap<Long, RefreshGeneration>()
    private val navViews = HashMap<Section, TextView>()

    private lateinit var groupsView: RecyclerView
    private lateinit var itemsView: RecyclerView
    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var searchBox: EditText
    private lateinit var stateBox: View
    private lateinit var stateText: TextView
    private lateinit var stateProgress: ProgressBar
    private lateinit var stateAction: Button
    private lateinit var clock: TextView
    private lateinit var liveHeader: View
    private lateinit var liveTimeline: GuideTimelineView
    private lateinit var liveGrid: LiveGuideGrid
    private lateinit var previewPanel: PreviewPanel
    private var previewAttached = false
    private var portrait = false
    private var liveLevel = LiveLevel.MENU
    private var vodLevel = LiveLevel.MENU
    private var restoreVodGrid = false
    private lateinit var vodHeader: View
    private var vodHeaderItem: MediaItem? = null
    private var vodLayoutPosted = false
    private var vodForeground = false
    private val vodLayoutUpdate = Runnable { vodLayoutPosted = false; updateVodColumns() }
    private data class VodSelection(val key: String, val position: Int)
    private val vodSelections = LinkedHashMap<String, VodSelection>()
    private val vodGroups = HashMap<Section, String>()
    private var liveListingReturn: LiveListingReturn? = null
    private var pendingLiveListingFocus: LiveListingReturn? = null
    private var pendingCategoryFocus: CategoryFocusRequest? = null
    private var unfocusedCategoryEntryKey: Int? = null
    private val liveListingPreview = LiveStreamMemory()
    private var previewReturnJob: Job? = null
    private var root: ViewGroup? = null
    private var navRail: View? = null
    private var contentColumn: View? = null
    /** Section heading shown above the channel details while the guide fills the screen without the page header. */
    private var liveHeading: TextView? = null
    /** Category whose channels the guide currently shows; -1 while loading or while a locked category waits for its PIN. */
    private var loadedGroup = -1
    private var focusedGroup = -1
    private val loadFocusedGroup = Runnable { showFocusedGroup() }
    /** Category name and channel URL to open in the guide once the TV categories have loaded. */
    private var pendingGuide: Pair<String?, String?>? = null
    private var pendingGuidePlaylistId = 0L
    private var pendingGuideSourceIdentity = ""
    private var explicitGuideGeneration = 0L
    private var explicitGuideInputGeneration: Long? = null
    private var returningFromPreviewPlayer = false
    private val previewObserver = {
        previewPanel.render(app.livePlayback)
        liveGrid.setPlaying(app.livePlayback.current)
    }
    private val handler = Handler(Looper.getMainLooper())
    private val clockTick = object : Runnable {
        override fun run() {
            clock.text = Format.clock()
            if (section == Section.TV) liveGrid.refresh()
            handler.postDelayed(this, 20_000)
        }
    }

    private lateinit var groupAdapter: GroupAdapter
    private lateinit var itemAdapter: ItemAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!app.isTrustedBuild) {
            setContentView(R.layout.activity_untrusted_signer)
            findViewById<TextView>(R.id.signing_error_message).setText(
                when {
                    app.brandStatus != com.youriptv.app.BrandIntegrity.Result.OK -> R.string.integrity_rebrand_message
                    app.signingStatus == SigningStatus.UNTRUSTED -> R.string.signing_untrusted_message
                    else -> R.string.signing_unavailable_message
                }
            )
            findViewById<Button>(R.id.signing_error_close).apply {
                setOnClickListener { finish() }
                requestFocus()
            }
            return
        }
        setContentView(R.layout.activity_main)
        portrait = resources.getBoolean(R.bool.is_portrait)
        root = findViewById(R.id.main_root)
        navRail = findViewById(R.id.nav_rail)
        contentColumn = findViewById(R.id.content_column)
        groupsView = findViewById(R.id.groups)
        itemsView = findViewById(R.id.items)
        title = findViewById(R.id.section_title)
        status = findViewById(R.id.status)
        liveHeading = findViewById(R.id.live_heading)
        val syncHeading = { _: android.text.Editable? -> updateLiveHeading() }
        title.doAfterTextChanged(syncHeading)
        status.doAfterTextChanged(syncHeading)
        searchBox = findViewById(R.id.search_box)
        stateBox = findViewById(R.id.state_container)
        stateText = findViewById(R.id.state_text)
        stateProgress = findViewById(R.id.progress)
        stateAction = findViewById(R.id.state_action)
        clock = findViewById(R.id.clock)
        liveHeader = findViewById(R.id.live_header)
        liveTimeline = findViewById(R.id.live_timeline)
        previewPanel = PreviewPanel(findViewById(R.id.preview_frame))
        vodHeader = findViewById(R.id.vod_header)
        if (savedInstanceState != null) {
            restoreVodGrid = savedInstanceState.getBoolean("vod_grid_focus")
            section = savedInstanceState.getString("vod_section")?.let { name -> Section.entries.firstOrNull { it.name == name } } ?: Section.TV
            savedInstanceState.getBundle("vod_groups")?.let { bundle ->
                for (s in listOf(Section.MOVIES, Section.SHOWS)) bundle.getString(s.name)?.let { vodGroups[s] = it }
            }
            savedInstanceState.getBundle("vod_selections")?.let { bundle ->
                for (key in bundle.keySet().take(64)) bundle.getBundle(key)?.let { value ->
                    value.getString("key")?.let { vodSelections[key] = VodSelection(it, value.getInt("position")) }
                }
            }
        }

        groupAdapter = GroupAdapter(
            portrait,
            { _, pos -> if (tvLevels()) openGroupGuide(pos) else selectGroup(pos, focusItems = true) },
            { g, pos -> groupOptions(groupEntries[pos], g) },
            { pos -> onGroupFocused(pos) },
        )
        groupsView.layoutManager = LinearLayoutManager(this, if (portrait) RecyclerView.HORIZONTAL else RecyclerView.VERTICAL, false)
        groupsView.adapter = groupAdapter
        itemAdapter = ItemAdapter(
            { item, position ->
                rememberVodSelection(item, position)
                if (section == Section.RECORDINGS) recordingClick(item) else Nav.open(this, item, itemAdapter.items)
            },
            { item, position ->
                rememberVodSelection(item, position)
                if (section == Section.RECORDINGS) recordingOptions(item) else itemOptions(item)
            },
            ::rememberVodSelection,
        )
        itemsView.layoutManager = LinearLayoutManager(this)
        itemsView.adapter = itemAdapter
        itemsView.setHasFixedSize(true)
        // RecyclerView is still computing its layout during this callback. Apply the new span after panels resize.
        itemsView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleVodLayout() }
        (vodHeader.parent as View).addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleVodLayout() }
        liveGrid = LiveGuideGrid(
            this, itemsView, liveTimeline, findViewById(R.id.live_title), findViewById(R.id.live_meta),
            findViewById(R.id.live_desc),
            { item, channels ->
                app.livePlayback.select(this, item, channels) {
                    returningFromPreviewPlayer = Nav.fullscreenPreview(this)
                }
            },
            { item -> itemOptionList(item) },
            { showCategories() },
            interactionGeneration = { userInputGeneration },
        )

        buildNav(findViewById(R.id.nav_container), portrait)
        setupSearch()
        observeRefreshes()

        if (!portrait) window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, now -> followFocus(now) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                liveGrid.cancelPendingFocus()
                explicitGuideInputGeneration = null
                val f = currentFocus
                when {
                    vodMode() && !portrait && playlist != null -> when (vodLevel) {
                        LiveLevel.GUIDE -> showVodCategories()
                        LiveLevel.CATEGORIES -> showVodMenu()
                        LiveLevel.MENU -> confirmExit()
                    }
                    // Guide: first back to "now" if browsing other times, then to the categories; categories: to the menu.
                    section == Section.TV && playlist != null -> when (liveLevel) {
                        LiveLevel.GUIDE -> if (!liveGrid.isAtNow()) liveGrid.jumpToNow() else showCategories()
                        LiveLevel.CATEGORIES -> showMenu()
                        LiveLevel.MENU -> confirmExit()
                    }
                    f != null && isInside(f, itemsView) && groupsView.visibility == View.VISIBLE && groupAdapter.itemCount > 0 -> focusGroups()
                    f != null && (isInside(f, itemsView) || isInside(f, groupsView) || f === searchBox) -> navViews[section]?.requestFocus()
                    f == null || navViews.values.none { it === f } -> { if (navViews[section]?.requestFocus() != true) confirmExit() }
                    else -> confirmExit()
                }
            }
        })

        PlayerActivity.takeLeftWhileWatchingLive(this)
        pendingResume = StartupPlaybackPolicy.onCreate(app.settings.resumeLastChannel,
            app.claimFirstMainLaunch(), savedInstanceState != null,
            savedInstanceState?.getBoolean("startup_resume_pending", false) == true,
            intent.hasExtra(EXTRA_GUIDE_CHANNEL))
        takeGuideRequest(intent)
    }

    // Launchers such as Projectivity relaunch with an intent that differs from the task's root intent, so singleTask
    // removes the player above this screen. Restart the live channel that was playing, as a cold start would.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!app.isTrustedBuild) return
        PlayerActivity.takeLeftWhileWatchingLive(this)
        if (StartupPlaybackPolicy.onNewIntent(app.settings.resumeLastChannel,
                intent.action == Intent.ACTION_MAIN, intent.hasExtra(EXTRA_GUIDE_CHANNEL))) pendingResume = true
        takeGuideRequest(intent)
    }

    /** The player's "TV guide" action reopens Live TV at the playing channel's category and row. */
    private fun takeGuideRequest(intent: Intent) {
        val url = intent.getStringExtra(EXTRA_GUIDE_CHANNEL) ?: return
        val group = intent.getStringExtra(EXTRA_GUIDE_GROUP)
        val sourceId = intent.getLongExtra(EXTRA_GUIDE_PLAYLIST, 0L)
        openGuide(group, url, sourceId, intent.getStringExtra(EXTRA_GUIDE_SOURCE_IDENTITY))
    }

    private fun clearGuideRequest() {
        intent.removeExtra(EXTRA_GUIDE_CHANNEL)
        intent.removeExtra(EXTRA_GUIDE_GROUP)
        intent.removeExtra(EXTRA_GUIDE_PLAYLIST)
        intent.removeExtra(EXTRA_GUIDE_SOURCE_IDENTITY)
    }

    private var pendingResume = false
    private var lastBackAt = 0L
    private var shownStamp: Int? = null
    private var userInputGeneration = 0L

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pendingCategoryFocus?.cancel()
            userInputGeneration++
        }
        return super.dispatchTouchEvent(event)
    }

    // Entering the nav rail with LEFT lands on the active section, not the geometrically nearest item.
    override fun dispatchAppKeyEvent(event: KeyEvent): Boolean {
        if (!app.isTrustedBuild) return super.dispatchAppKeyEvent(event)
        if (event.keyCode == unfocusedCategoryEntryKey) {
            if (event.action == KeyEvent.ACTION_UP) unfocusedCategoryEntryKey = null
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            pendingCategoryFocus?.cancel()
            userInputGeneration++
        }
        val focused = currentFocus
        if (tvLevels() && liveLevel == LiveLevel.CATEGORIES && event.action == KeyEvent.ACTION_DOWN &&
            event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            val p = playlist
            val restored = pendingLiveListingFocus?.takeIf { p != null &&
                it.matches(p.id, app.repo.playlist(p.id)?.let(app.repo::sourceIdentity).orEmpty()) }
            val category = restored?.unfocusedCategoryIndex(groupEntries.map(::groupKey), focused != null) ?: -1
            if (category >= 0 && category == selectedGroup) {
                unfocusedCategoryEntryKey = event.keyCode
                openGroupGuide(category)
                return true
            }
        }
        if (vodMode() && !portrait && focused != null && event.action == KeyEvent.ACTION_DOWN && vodLevelKey(event, focused)) return true
        if (section == Section.TV && focused != null && isInside(focused, itemsView) && liveGrid.handleKey(event)) {
            return true
        }
        if (tvLevels() && focused != null && event.action == KeyEvent.ACTION_DOWN && tvLevelKey(event, focused)) return true
        if (section == Section.TV && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
            focused != null && isInside(focused, groupsView) && itemAdapter.itemCount > 0) {
            focusItemAt(liveGrid.focusedRow)
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
            !resources.getBoolean(R.bool.is_portrait)) {
            val f = currentFocus
            if (f != null && f !is EditText && navViews.values.none { it === f }) {
                val next = f.focusSearch(View.FOCUS_LEFT)
                if (next != null && navViews.values.any { it === next }) {
                    navViews[section]?.let { if (it.requestFocus()) return true }
                }
                // Likewise, leaving the item list lands on the selected group rather than the nearest row.
                if (next != null && groupsView.visibility == View.VISIBLE && isInside(next, groupsView) && !isInside(f, groupsView)) {
                    focusGroups(); return true
                }
            }
        }
        // UP/DOWN at either end of the groups or items list stays there instead of jumping into the nav rail.
        if (event.action == KeyEvent.ACTION_DOWN && !resources.getBoolean(R.bool.is_portrait) &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || event.keyCode == KeyEvent.KEYCODE_DPAD_UP)) {
            val f = currentFocus
            if (f != null && (isInside(f, groupsView) || isInside(f, itemsView))) {
                val next = f.focusSearch(if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) View.FOCUS_DOWN else View.FOCUS_UP)
                if (next != null && navViews.values.any { it === next }) return true
            }
        }
        return super.dispatchAppKeyEvent(event)
    }

    internal fun markReturningFromCurrentStream() { returningFromPreviewPlayer = true }

    // ---------------- Live TV levels (menu / categories / guide) ----------------

    private fun tvLevels() = section == Section.TV && !portrait && playlist != null

    private fun tvLevelKey(event: KeyEvent, focused: View): Boolean {
        val inGroups = isInside(focused, groupsView)
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (inGroups) { showMenu(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focused === navViews[Section.TV] && groupEntries.isNotEmpty()) { showCategories(); return true }
                if (inGroups) {
                    groupsView.findContainingViewHolder(focused)?.bindingAdapterPosition
                        ?.takeIf { it != RecyclerView.NO_POSITION }?.let { openGroupGuide(it) }
                    return true
                }
            }
            // The category list wraps around at either end.
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (inGroups && groupAdapter.itemCount > 1) {
                val pos = groupsView.findContainingViewHolder(focused)?.bindingAdapterPosition ?: return false
                val last = groupAdapter.itemCount - 1
                val up = event.keyCode == KeyEvent.KEYCODE_DPAD_UP
                if ((up && pos == 0) || (!up && pos == last)) {
                    if (event.repeatCount == 0) focusGroupAt(if (up) last else 0)
                    return true
                }
            }
        }
        return false
    }

    /** Keeps the visible level in step with wherever focus lands (remote, touch, or a list reload). */
    private fun followFocus(view: View?) {
        if (view == null) return
        if (vodMode() && !portrait) {
            when {
                navViews.values.any { it === view } -> setVodLevel(LiveLevel.MENU)
                isInside(view, groupsView) -> setVodLevel(LiveLevel.CATEGORIES)
                isInside(view, itemsView) -> setVodLevel(LiveLevel.GUIDE)
            }
            return
        }
        if (!tvLevels()) return
        if (explicitGuideOwnsNavigation() && !isInside(view, itemsView)) return
        when {
            navViews.values.any { it === view } -> setLiveLevel(LiveLevel.MENU)
            isInside(view, groupsView) -> setLiveLevel(LiveLevel.CATEGORIES)
            isInside(view, itemsView) -> setLiveLevel(LiveLevel.GUIDE)
        }
    }

    private fun vodMode() = section == Section.MOVIES || section == Section.SHOWS

    private fun vodCategoryKey(): String {
        val group = groupEntries.getOrNull(selectedGroup)
        return "${playlist?.id}:${section.name}:${group?.special ?: group?.info?.name.orEmpty()}"
    }

    private fun groupKey(entry: GroupEntry) = entry.special?.let { "special:$it" } ?: "group:${entry.info.name}"

    /** Keep browsing and playback separate: highlighting another channel must not retune the preview. */
    private fun rememberLiveListing(capturePreview: Boolean = true) {
        if (section != Section.TV || !::liveGrid.isInitialized) return
        val p = playlist ?: return
        val freshSource = app.repo.playlist(p.id) ?: return
        val identity = app.repo.sourceIdentity(freshSource)
        if (identity != app.repo.sourceIdentity(p)) return
        val before = liveListingReturn
        if (!capturePreview && before != null && !before.matches(p.id, identity)) {
            liveListingReturn = null
            liveListingPreview.clear()
            return
        }
        val entry = groupEntries.getOrNull(selectedGroup) ?: return
        if (liveGrid.items.any { it.playlistId != p.id }) return
        val key = groupKey(entry)
        val focused = if (loadedGroup == selectedGroup && loadJob?.isActive != true)
            liveGrid.items.getOrNull(liveGrid.focusedRow)?.url
        else before?.takeIf { it.matches(p.id, identity) && it.categoryKey == key }?.focusedUrl
        liveListingReturn = LiveListingReturn(p.id, identity, key, focused)
        if (!capturePreview) return
        val playing = app.livePlayback.current?.takeIf { it.playlistId == p.id && !it.isLocal }
        if (playing != null) liveListingPreview.remember(playing, app.livePlayback.queue, freshSource)
        else liveListingPreview.clear()
    }

    /** Reopen only the preview that actually played here, with fresh source and parental checks. */
    private fun restoreLivePreview() {
        val saved = liveListingReturn ?: return
        val p = playlist ?: return
        if (!saved.matches(p.id, app.repo.sourceIdentity(p))) {
            liveListingReturn = null
            liveListingPreview.clear()
            return
        }
        if (section != Section.TV || !previewAttached || pendingGuide != null || intent.hasExtra(EXTRA_GUIDE_CHANNEL) ||
            returningFromPreviewPlayer || pendingResume || app.livePlayback.player != null || previewReturnJob?.isActive == true) return
        val key = liveListingPreview.key?.takeIf { it.playlistId == p.id } ?: return
        val input = userInputGeneration
        val guideGeneration = explicitGuideGeneration
        val restrictions = app.settings.restrictionStamp()
        previewReturnJob = lifecycleScope.launch {
            val (source, row, freshRows) = withContext(Dispatchers.IO) {
                val source = app.repo.playlist(key.playlistId)
                Triple(source, source?.let { app.repo.itemByUrl(it.id, key.url) },
                    if (source != null) app.repo.items(source.id, ItemKind.LIVE, null) else emptyList())
            }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || isFinishing || section != Section.TV ||
                !previewAttached || liveListingReturn !== saved || playlist?.id != p.id ||
                app.settings.activePlaylistId != p.id || userInputGeneration != input ||
                explicitGuideGeneration != guideGeneration || pendingGuide != null || intent.hasExtra(EXTRA_GUIDE_CHANNEL) ||
                app.settings.restrictionStamp() != restrictions || app.livePlayback.player != null ||
                app.repo.playlist(p.id)?.let(app.repo::sourceIdentity) != saved.sourceIdentity) return@launch
            val item = liveListingPreview.resolve(source, row) ?: return@launch
            if (item.isLocal || app.settings.isGroupHidden(item.group) || app.settings.isGroupLocked(item.group)) return@launch
            val visible = freshRows.filter { !app.settings.isGroupHidden(it.group) && !app.settings.isGroupLocked(it.group) }
            val queue = liveListingPreview.queue(item, visible)
            // Normal selection owns the final catalog/PIN/connection-limit checks; never expand fullscreen here.
            app.livePlayback.select(this@MainActivity, item, queue) { }
        }
    }
    private fun rememberVodSelection(item: MediaItem, position: Int) {
        // Touch activation need not focus a view, so remember it before opening details/options too.
        if (!vodMode()) return
        vodSelections[vodCategoryKey()] = VodSelection(VodGridPolicy.key(item), position)
        if (vodSelections.size > 64) vodSelections.remove(vodSelections.keys.first())
        showVodSelection(item, position)
    }

    private fun showVodSelection(item: MediaItem?, position: Int = 0) {
        vodHeaderItem = item
        findViewById<TextView>(R.id.vod_title).text = item?.name ?: section.label
        findViewById<TextView>(R.id.vod_meta).text = if (item == null) "Choose a category to browse" else
            listOf(item.group, "${position + 1} / ${itemAdapter.itemCount}").filter { it.isNotBlank() }.joinToString("  ·  ")
        val artwork = findViewById<ImageView>(R.id.vod_art)
        if (artwork.visibility == View.VISIBLE) ImageLoader.load(artwork, item?.logo.orEmpty(), R.drawable.ic_channel, 640)
        else ImageLoader.clear(artwork)
    }

    private fun scheduleVodLayout() {
        if (vodLayoutPosted || !canUpdateVodLayout()) return
        vodLayoutPosted = true
        itemsView.postOnAnimation(vodLayoutUpdate)
    }

    private fun canUpdateVodLayout(): Boolean =
        app.isTrustedBuild && ::itemsView.isInitialized && vodMode() && vodForeground && !isFinishing && !isDestroyed &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            itemsView.isAttachedToWindow && itemsView.isShown && itemsView.windowVisibility == View.VISIBLE

    private fun stopVodLayoutUpdates() {
        if (::itemsView.isInitialized) itemsView.removeCallbacks(vodLayoutUpdate)
        vodLayoutPosted = false
    }

    /** Size only the VOD content against its actual visible window; no global orientation/inset policy changes. */
    private fun visibleVodHeight(view: View): Int {
        val frame = Rect()
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        view.getWindowVisibleDisplayFrame(frame)
        val top = location[1] + view.paddingTop
        val bottom = location[1] + view.height - view.paddingBottom
        return if (frame.height() > 0) (minOf(bottom, frame.bottom) - maxOf(top, frame.top)).coerceAtLeast(0)
        else (bottom - top).coerceAtLeast(0)
    }

    private fun updateVodColumns() {
        if (!canUpdateVodLayout()) return
        val layout = itemsView.layoutManager as? GridLayoutManager ?: return
        if (itemsView.isComputingLayout) { scheduleVodLayout(); return }
        val density = resources.displayMetrics.density
        val column = vodHeader.parent as View
        val columnHeight = visibleVodHeight(column)
        if (columnHeight <= 0 || itemsView.width <= 0) return
        val television = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        val header = VodGridPolicy.header((columnHeight / density).toInt(), television, portrait)
        val geometryChanged = applyVodHeader(header)
        val widthDp = ((itemsView.width - itemsView.paddingLeft - itemsView.paddingRight) / density).toInt()
        val count = VodGridPolicy.columns(widthDp, television)
        if (layout.spanCount != count) layout.spanCount = count
        // Header changes first cause a new layout. Do not bind poster limits from the previous, shorter viewport.
        if (geometryChanged || column.isLayoutRequested || itemsView.isLayoutRequested) { scheduleVodLayout(); return }
        val viewport = visibleVodHeight(itemsView)
        if (viewport > 0) {
            val caption = (itemsView.findViewHolderForAdapterPosition((layout.findFirstVisibleItemPosition()).coerceAtLeast(0)) as? ItemAdapter.VH)
                ?.name ?: return
            itemAdapter.setPosterSizing(VodGridPolicy.posterSizing(viewport, density, caption.lineHeight, fontPadding(caption)))
        }
    }

    private fun fontPadding(view: TextView): Int {
        if (!view.includeFontPadding) return 0
        val font = view.paint.fontMetricsInt
        return (font.ascent - font.top).coerceAtLeast(0) + (font.bottom - font.descent).coerceAtLeast(0)
    }

    private fun applyVodHeader(presentation: VodGridPolicy.HeaderPresentation): Boolean {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        var changed = false
        fun visibility(view: View, value: Int) {
            if (view.visibility != value) { view.visibility = value; changed = true }
        }
        val padding = dp(if (presentation.compact) 6 else 10)
        if (vodHeader.paddingTop != padding || vodHeader.paddingBottom != padding) {
            vodHeader.setPadding(padding, padding, padding, padding)
            changed = true
        }
        val heading = findViewById<TextView>(R.id.vod_title)
        val headingSp = if (presentation.compact) { if (presentation.heightDp < 56) 16f else 18f } else 25f
        val headingPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, headingSp, resources.displayMetrics)
        if (kotlin.math.abs(heading.textSize - headingPx) > 0.5f) { heading.textSize = headingSp; changed = true }
        val lines = if (presentation.compact) 1 else 2
        if (heading.maxLines != lines) { heading.maxLines = lines; changed = true }
        // Font metrics are read after setting the text size, including Android's enlarged/nonlinear fonts.
        val height = VodGridPolicy.headerHeightPx(presentation, density, heading.lineHeight, fontPadding(heading))
        if (vodHeader.layoutParams.height != height) {
            vodHeader.layoutParams = vodHeader.layoutParams.apply { this.height = height }
            changed = true
        }
        val metadata = findViewById<TextView>(R.id.vod_meta)
        val metadataSp = if (presentation.compact) 12f else 14f
        val metadataPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, metadataSp, resources.displayMetrics)
        if (kotlin.math.abs(metadata.textSize - metadataPx) > 0.5f) { metadata.textSize = metadataSp; changed = true }
        if (metadata.maxLines != lines) { metadata.maxLines = lines; changed = true }
        val metadataTop = dp(if (presentation.compact) 2 else 8)
        if (metadata.paddingTop != metadataTop) {
            metadata.setPadding(metadata.paddingLeft, metadataTop, metadata.paddingRight, metadata.paddingBottom)
            changed = true
        }
        visibility(metadata, if (presentation.showMetadata) View.VISIBLE else View.GONE)
        visibility(findViewById(R.id.vod_hint), if (presentation.showHint) View.VISIBLE else View.GONE)
        val artwork = findViewById<ImageView>(R.id.vod_art)
        val artVisibility = if (presentation.compact) View.GONE else View.VISIBLE
        if (artwork.visibility != artVisibility) {
            visibility(artwork, artVisibility)
            if (artVisibility == View.VISIBLE) ImageLoader.load(artwork, vodHeaderItem?.logo.orEmpty(), R.drawable.ic_channel, 640)
            else ImageLoader.clear(artwork)
        }
        // Keep the existing page heading/count placement: moving the count into the system status-bar
        // area would require the separate global window-inset policy change excluded from this release.
        visibility(title, View.VISIBLE)
        visibility(status, View.VISIBLE)
        val bottom = dp(if (presentation.compact) 8 else 24)
        if (itemsView.paddingBottom != bottom) {
            itemsView.setPadding(itemsView.paddingLeft, itemsView.paddingTop, itemsView.paddingRight, bottom)
            changed = true
        }
        return changed
    }

    private fun setVodLevel(level: LiveLevel) {
        vodLevel = level
        if (portrait || !vodMode()) return
        navRail?.visibility = if (level == LiveLevel.MENU) View.VISIBLE else View.GONE
        groupsView.visibility = if (level == LiveLevel.GUIDE) View.GONE else View.VISIBLE
        sizeContentColumn()
    }

    private fun showVodCategories() {
        setVodLevel(LiveLevel.CATEGORIES)
        if (groupEntries.isNotEmpty()) focusGroupAt(selectedGroup) else showVodMenu()
    }

    private fun showVodMenu() {
        setVodLevel(LiveLevel.MENU)
        navViews[section]?.requestFocus()
    }

    private fun vodLevelKey(event: KeyEvent, focus: View): Boolean {
        if (isInside(focus, groupsView)) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { showVodMenu(); return true }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                val pos = groupsView.findContainingViewHolder(focus)?.bindingAdapterPosition ?: return true
                if (pos != RecyclerView.NO_POSITION) selectGroup(pos, focusItems = true)
                return true
            }
        }
        if (focus === navViews[section] && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && groupEntries.isNotEmpty()) {
            showVodCategories(); return true
        }
        if (!isInside(focus, itemsView)) return false
        val at = itemsView.findContainingViewHolder(focus)?.bindingAdapterPosition ?: return false
        if (at == RecyclerView.NO_POSITION) return false
        val span = (itemsView.layoutManager as? GridLayoutManager)?.spanCount ?: return false
        val next = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (at % span == 0) { showVodCategories(); return true }
                VodGridPolicy.move(at, itemAdapter.itemCount, span, horizontal = -1)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> VodGridPolicy.move(at, itemAdapter.itemCount, span, horizontal = 1)
            KeyEvent.KEYCODE_DPAD_UP -> VodGridPolicy.move(at, itemAdapter.itemCount, span, vertical = -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> VodGridPolicy.move(at, itemAdapter.itemCount, span, vertical = 1)
            else -> return false
        }
        if (next != at && next >= 0) focusItemAt(next)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("startup_resume_pending", pendingResume)
        if (app.isTrustedBuild && ::itemAdapter.isInitialized) {
            if (vodMode()) outState.putString("vod_section", section.name)
            outState.putBoolean("vod_grid_focus", vodMode() && (portrait || vodLevel == LiveLevel.GUIDE))
            outState.putBundle("vod_groups", Bundle().apply { vodGroups.forEach { (s, key) -> putString(s.name, key) } })
            outState.putBundle("vod_selections", Bundle().apply { vodSelections.forEach { (category, selection) ->
                putBundle(category, Bundle().apply { putString("key", selection.key); putInt("position", selection.position) })
            } })
        }
        super.onSaveInstanceState(outState)
    }

    private fun setLiveLevel(level: LiveLevel) {
        val target = if (section == Section.TV) level else LiveLevel.MENU
        if (target == LiveLevel.GUIDE) handler.removeCallbacks(loadFocusedGroup)
        if (target == liveLevel) return
        if (target == LiveLevel.GUIDE) liveGrid.openAtNow()
        liveLevel = target
        if (portrait) return
        root?.let { TransitionManager.beginDelayedTransition(it, ChangeBounds().setDuration(220)) }
        navRail?.visibility = if (target == LiveLevel.MENU) View.VISIBLE else View.GONE
        sizeContentColumn()
        if (section == Section.TV) groupsView.visibility = if (target == LiveLevel.GUIDE) View.GONE else View.VISIBLE
        // The categories and guide drop the page header; its heading moves beside the fixed-size preview.
        val headerVisibility = if (target == LiveLevel.MENU) View.VISIBLE else View.GONE
        title.visibility = headerVisibility
        status.visibility = headerVisibility
        updateLiveHeading()
    }

    /**
     * In the categories and guide levels the guide keeps its full-screen size, so opening the categories slides it
     * right (partly off screen) without squeezing the timeline. The menu level fits the space left.
     */
    private fun sizeContentColumn() {
        val column = contentColumn ?: return
        val lp = column.layoutParams as? LinearLayout.LayoutParams ?: return
        val fixed = section == Section.TV && liveLevel != LiveLevel.MENU
        val width = if (fixed) root?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels else 0
        val weight = if (fixed) 0f else 1f
        if (lp.width != width || lp.weight != weight) {
            lp.width = width
            lp.weight = weight
            column.layoutParams = lp
        }
    }

    private fun updateLiveHeading() {
        val heading = liveHeading ?: return
        heading.text = listOf(title.text, status.text).filter { it.isNotBlank() }.joinToString("  ·  ")
        heading.visibility = if (liveLevel != LiveLevel.MENU && heading.text.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun showCategories() {
        liveGrid.cancelPendingFocus()
        explicitGuideInputGeneration = null
        if (groupEntries.isEmpty()) return
        setLiveLevel(LiveLevel.CATEGORIES)
        focusGroups()
    }

    private fun showMenu() {
        liveGrid.cancelPendingFocus()
        handler.removeCallbacks(loadFocusedGroup)
        setLiveLevel(LiveLevel.MENU)
        navViews[Section.TV]?.requestFocus()
    }

    private fun focusGroupAt(pos: Int) {
        if (tvLevels()) {
            val entry = groupEntries.getOrNull(pos) ?: return
            val p = playlist ?: return
            pendingCategoryFocus?.cancel()
            val policy = LiveCategoryFocus(groupKey(entry), userInputGeneration, groupSelectionGeneration)
            CategoryFocusRequest(policy, p.id, app.repo.sourceIdentity(p)).also {
                pendingCategoryFocus = it
                it.start(pos)
            }
            return
        }
        val lm = groupsView.layoutManager as LinearLayoutManager
        val v = lm.findViewByPosition(pos)
        if (v != null && v.isLaidOut && !groupsView.isLayoutRequested && v.requestFocus()) return
        // The list may have been hidden behind the guide since it was filled, so focus its row once it has been laid out.
        groupsView.scrollToPosition(pos)
        groupsView.doOnNextLayout { lm.findViewByPosition(pos)?.requestFocus() }
        groupsView.requestLayout()
    }

    /** RecyclerView rebinding and the category panel transition can outlive a single post/layout callback. */
    private inner class CategoryFocusRequest(
        private val policy: LiveCategoryFocus,
        private val sourceId: Long,
        private val sourceIdentity: String,
    ) {
        private var cancelled = false
        private var observer: ViewTreeObserver? = null
        private val initial = Runnable { tryFocus() }
        private val timeout = Runnable { cancel() }
        private val preDraw = ViewTreeObserver.OnPreDrawListener { tryFocus(); true }
        private val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) tryFocus() }
        private val attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { observeWindow(); groupsView.post(initial) }
            override fun onViewDetachedFromWindow(view: View) { cancel() }
        }

        fun start(position: Int) {
            groupsView.addOnAttachStateChangeListener(attachment)
            if (groupsView.isAttachedToWindow) observeWindow()
            groupsView.scrollToPosition(position)
            groupsView.requestLayout()
            groupsView.post(initial)
            groupsView.postDelayed(timeout, 5_000L)
        }

        private fun observeWindow() {
            if (cancelled) return
            val current = groupsView.viewTreeObserver
            if (observer === current) return
            observer = current
            current.addOnPreDrawListener(preDraw)
            current.addOnWindowFocusChangeListener(windowFocus)
        }

        private fun tryFocus() {
            if (cancelled) return
            if (pendingCategoryFocus !== this || !tvLevels() || liveLevel != LiveLevel.CATEGORIES ||
                playlist?.id != sourceId ||
                groupsView.adapter !== groupAdapter || isFinishing || isDestroyed) {
                cancel()
                return
            }
            val keys = groupEntries.map(::groupKey)
            val position = keys.indexOf(policy.categoryKey)
            val entry = groupEntries.getOrNull(position)
            val holder = position.takeIf { it >= 0 }?.let { groupsView.findViewHolderForAdapterPosition(it) as? GroupAdapter.VH }
            val row = holder?.itemView
            val boundKey = if (entry != null && holder != null && holder.bindingAdapterPosition == position &&
                holder.name.text.toString() == entry.info.name) policy.categoryKey else null
            val step = policy.step(keys, userInputGeneration, groupSelectionGeneration,
                groupsView.isAttachedToWindow && groupsView.hasWindowFocus(),
                !groupsView.isLayoutRequested && row != null && row.isLaidOut && row.isShown,
                boundKey, row?.hasFocus() == true, touchMode = row?.isInTouchMode == true)
            when (step) {
                LiveCategoryFocus.Step.CANCEL, LiveCategoryFocus.Step.COMPLETE -> cancel()
                LiveCategoryFocus.Step.FOCUS, LiveCategoryFocus.Step.FOCUS_FROM_TOUCH -> {
                    // Read source provenance only when a bound row is ready, not on every waiting frame.
                    if (app.repo.playlist(sourceId)?.let(app.repo::sourceIdentity) != sourceIdentity) cancel()
                    // A touch-selected section can leave TV rows unfocusable until touch mode ends.
                    // End it on this owned target, before the first remote key chooses the default row.
                    else if (step == LiveCategoryFocus.Step.FOCUS_FROM_TOUCH) row?.requestFocusFromTouch()
                    else row?.requestFocus()
                }
                LiveCategoryFocus.Step.WAIT -> Unit
            }
        }

        fun cancel() {
            if (cancelled) return
            cancelled = true
            groupsView.removeCallbacks(initial)
            groupsView.removeCallbacks(timeout)
            groupsView.removeOnAttachStateChangeListener(attachment)
            observer?.takeIf { it.isAlive }?.let {
                it.removeOnPreDrawListener(preDraw)
                it.removeOnWindowFocusChangeListener(windowFocus)
            }
            observer = null
            if (pendingCategoryFocus === this) pendingCategoryFocus = null
        }
    }
    /** Moving through the categories re-filters the guide beside them after a short pause; it never tunes a channel. */
    private fun explicitGuideOwnsNavigation(): Boolean {
        val owner = explicitGuideInputGeneration ?: return false
        if (section != Section.TV || owner != userInputGeneration) {
            explicitGuideInputGeneration = null
            return false
        }
        return true
    }

    private fun onGroupFocused(pos: Int) {
        if (!tvLevels()) return
        handler.removeCallbacks(loadFocusedGroup)
        if (explicitGuideOwnsNavigation()) return
        focusedGroup = pos
        if (pos != selectedGroup) handler.postDelayed(loadFocusedGroup, 250)
    }

    private fun showFocusedGroup() {
        val pos = focusedGroup
        if (!tvLevels() || explicitGuideOwnsNavigation() || liveLevel != LiveLevel.CATEGORIES ||
            !groupsView.hasFocus() || pos == selectedGroup) return
        val focused = currentFocus?.let { groupsView.findContainingViewHolder(it)?.bindingAdapterPosition }
        if (focused != pos) return
        val entry = groupEntries.getOrNull(pos) ?: return
        if (entry.special == null && app.settings.isGroupLocked(entry.info.name)) showLockedGroup(pos, entry)
        else selectGroup(pos, focusItems = false)
    }

    /** A locked category only says so while browsing; its channel names appear after OK and the parental PIN. */
    private fun showLockedGroup(pos: Int, entry: GroupEntry) {
        if (selectedGroup != pos) groupSelectionGeneration++
        listLoadGeneration++
        loadJob?.cancel()
        selectedGroup = pos
        loadedGroup = -1
        groupAdapter.select(pos)
        title.text = "${Section.TV.label}  ·  ${entry.info.name}"
        itemAdapter.submit(emptyList(), emptySet())
        liveGrid.submit(emptyList(), emptySet(), 0)
        status.text = ""
        showState("\"${entry.info.name}\" is locked.\n\nPress OK and enter the parental PIN to open it.", progress = false)
    }

    /**
     * OK or RIGHT on a category slides to its guide at the first channel in playlist order.
     * Only Back from full screen ([openGuide]) returns to the playing channel.
     */
    private fun openGroupGuide(pos: Int) {
        explicitGuideInputGeneration = null
        handler.removeCallbacks(loadFocusedGroup)
        val p = playlist
        val entry = groupEntries.getOrNull(pos)
        val restored = pendingLiveListingFocus?.takeIf {
            p != null && entry != null && it.categoryKey == groupKey(entry) &&
                it.matches(p.id, app.repo.playlist(p.id)?.let(app.repo::sourceIdentity).orEmpty())
        }
        pendingLiveListingFocus = null
        liveGrid.openAtNow()
        if (pos == loadedGroup && loadJob?.isActive != true && liveGrid.items.isNotEmpty()) {
            val at = restored?.focusedUrl?.let { LiveListingReturn.focusedIndex(liveGrid.items, restored.playlistId, it) }
                ?.takeIf { it >= 0 } ?: 0
            focusItemAt(at)
        } else selectGroup(pos, focusItems = true, focusUrl = restored?.focusedUrl, restoreLiveFocus = restored != null)
    }

    private fun guideGroupPos(group: String?): Int =
        groupEntries.indexOfFirst { it.special == null && it.info.name == group }.takeIf { it >= 0 }
            ?: groupEntries.indexOfFirst { it.special == SPECIAL_ALL }

    /** Opens the Live TV guide on [url] in [group] (or All channels when that category is hidden or missing). */
    private fun openGuide(group: String?, url: String?, sourceId: Long = playlist?.id ?: 0L, sourceIdentity: String? = null) {
        ++explicitGuideGeneration
        pendingResume = false
        ++listLoadGeneration
        ++groupSelectionGeneration
        loadJob?.cancel()
        handler.removeCallbacks(loadFocusedGroup)
        val requested = if (sourceId > 0) app.repo.playlist(sourceId) else playlist
        val channel = if (requested != null && !url.isNullOrBlank()) app.repo.itemByUrl(requested.id, url) else null
        if ((sourceId > 0 && requested == null) || (!sourceIdentity.isNullOrBlank() &&
                requested?.let(app.repo::sourceIdentity) != sourceIdentity) ||
            (requested != null && !url.isNullOrBlank() && (channel == null || channel.kind != ItemKind.LIVE ||
                channel.isCatchup || app.settings.isGroupHidden(channel.group)))) {
            pendingGuide = null
            explicitGuideInputGeneration = null
            clearGuideRequest()
            Dialogs.toast(this, "This channel is no longer available from its playlist.")
            return
        }
        if (requested != null) {
            playlist = requested
            app.settings.activePlaylistId = requested.id
            findViewById<TextView>(R.id.playlist_name).text = requested.name
        }
        explicitGuideInputGeneration = userInputGeneration
        pendingGuide = (channel?.group ?: group) to url
        pendingGuidePlaylistId = requested?.id ?: 0L
        pendingGuideSourceIdentity = requested?.let(app.repo::sourceIdentity).orEmpty()
        // Retain the exact destination through rotation while category IO or a parental PIN is pending.
        intent.putExtra(EXTRA_GUIDE_CHANNEL, url).putExtra(EXTRA_GUIDE_GROUP, pendingGuide?.first)
            .putExtra(EXTRA_GUIDE_PLAYLIST, pendingGuidePlaylistId)
            .putExtra(EXTRA_GUIDE_SOURCE_IDENTITY, pendingGuideSourceIdentity)
        // onCreate has not selected a playlist or reached STARTED yet. Keep the destination for onResume.
        if (requested == null || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            section = Section.TV
            return
        }
        liveGrid.openAtNow()
        // Always reload the requested source; another playlist may contain the identical channel URL.
        showSection(Section.TV)
    }

    private fun confirmExit() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBackAt < 2500) finish()
        else { lastBackAt = now; Dialogs.toast(this, "Press BACK again to exit") }
    }

    override fun onStart() {
        super.onStart()
        if (app.isTrustedBuild && section == Section.TV) attachPreview()
    }

    override fun onStop() {
        stopVodLayoutUpdates()
        detachPreview()
        super.onStop()
    }

    private fun attachPreview() {
        if (previewAttached) return
        previewAttached = true
        app.livePlayback.ownerStarted(this)
        app.livePlayback.observe(previewObserver)
        app.livePlayback.attachPreview(previewPanel.playerView)
        previewObserver()
    }

    private fun detachPreview() {
        if (!previewAttached) return
        previewAttached = false
        app.livePlayback.removeObserver(previewObserver)
        app.livePlayback.detach(previewPanel.playerView)
        app.livePlayback.ownerStopped(this)
    }

    override fun onResume() {
        super.onResume()
        vodForeground = true
        if (!app.isTrustedBuild) return
        handler.post(clockTick)
        val active = app.repo.playlist(app.settings.activePlaylistId) ?: app.repo.playlists().firstOrNull()
        val changed = active?.id != playlist?.id || active?.lastUpdated != playlist?.lastUpdated
        playlist = active
        if (active != null) app.settings.activePlaylistId = active.id
        if (pendingGuide != null) {
            section = Section.TV
            if (pendingGuidePlaylistId == 0L && active != null) {
                pendingGuidePlaylistId = active.id
                pendingGuideSourceIdentity = app.repo.sourceIdentity(active)
                intent.putExtra(EXTRA_GUIDE_PLAYLIST, active.id)
                    .putExtra(EXTRA_GUIDE_SOURCE_IDENTITY, pendingGuideSourceIdentity)
            }
        }
        findViewById<TextView>(R.id.playlist_name).text = active?.name ?: "No playlist"
        updateSettingsLabel()
        // A changed restriction (PIN, locked groups, adult block, hiding) rebuilds the lists and drops the group unlocked earlier.
        val stamp = app.settings.restrictionStamp()
        val restrictionsChanged = shownStamp != null && stamp != shownStamp
        shownStamp = stamp
        if (restrictionsChanged) lastSection = null
        if (changed || restrictionsChanged || itemAdapter.itemCount == 0 || pendingGuide != null) showSection(section, requestFocus = itemAdapter.itemCount == 0)
        else if (section == Section.RECORDINGS) refreshRecordingsInPlace()
        else if (section == Section.TV) liveGrid.refreshSettings()
        else if (vodMode()) refreshVodFavorites()
        else itemAdapter.notifyItemRangeChanged(0, itemAdapter.itemCount)
        val before = channelAtPause
        channelAtPause = null
        val lastUrl = app.settings.lastChannelUrl
        if (!returningFromPreviewPlayer && active != null && !changed && !restrictionsChanged &&
            (revealAfterResume || (before != null && before != lastUrl))) {
            revealChannel(active, lastUrl)
        }
        // BACK from full screen lands on the channel now playing, even after zapping there.
        if (returningFromPreviewPlayer && section == Section.TV && !changed && !restrictionsChanged) {
            liveGrid.openAtNow()
            val current = app.livePlayback.current
            val idx = liveGrid.items.indexOfFirst { current != null && it.playlistId == current.playlistId && it.url == current.url }
            if (idx >= 0 && (idx != liveGrid.focusedRow || currentFocus?.let { isInside(it, itemsView) } != true)) focusItemAt(idx)
        }
        if (!returningFromPreviewPlayer) restoreLivePreview()
        returningFromPreviewPlayer = false
        revealAfterResume = false
        if (active != null) {
            maybeResumeLastChannel(active)
        }
        // A foreground launch, not Application.onCreate: a scheduled-job process must not
        // recursively start another startup refresh. The coordinator owns the once/process guard.
        app.refreshCoordinator.onFirstForegroundLaunch()
        scheduleVodLayout()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) scheduleVodLayout()
    }

    override fun onPause() {
        pendingCategoryFocus?.cancel()
        unfocusedCategoryEntryKey = null
        if (app.isTrustedBuild) rememberLiveListing()
        previewReturnJob?.cancel()
        vodForeground = false
        stopVodLayoutUpdates()
        super.onPause()
        handler.removeCallbacks(clockTick)
        if (app.isTrustedBuild) channelAtPause = app.settings.lastChannelUrl
    }

    private var channelAtPause: String? = null
    private var revealAfterResume = false

    private fun refreshVodFavorites() {
        val entry = groupEntries.getOrNull(selectedGroup) ?: return
        val hadFocus = currentFocus?.let { isInside(it, itemsView) } == true
        if (entry.special == SPECIAL_FAV || entry.special == SPECIAL_HISTORY || entry.special == SPECIAL_CONTINUE) {
            selectGroup(selectedGroup, focusItems = hadFocus)
            return
        }
        val pid = playlist?.id ?: return
        val target = section
        lifecycleScope.launch {
            val before = itemAdapter.items
            val (favs, rows) = withContext(Dispatchers.IO) {
                app.repo.favorites(pid).map { it.url }.toHashSet() to app.repo.withWatchProgress(before)
            }
            if (section != target || playlist?.id != pid || itemAdapter.items !== before) return@launch
            itemAdapter.submit(rows, favs)
        }
    }

    /** After returning from the player, puts focus on the channel that was last playing instead of the stale list position. */
    private fun revealChannel(p: Playlist, url: String) {
        if (url.isBlank()) return
        val idx = itemAdapter.items.indexOfFirst { it.url == url }
        if (idx >= 0) { focusItemAt(idx); return }
        if (section != Section.TV) return
        lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { app.repo.itemByUrl(p.id, url) } ?: return@launch
            val s = app.settings
            if (item.kind != ItemKind.LIVE || s.isGroupHidden(item.group) || s.isGroupLocked(item.group)) return@launch
            val pos = groupEntries.indexOfFirst { it.special == null && it.info.name == item.group }
            if (pos >= 0) selectGroup(pos, focusItems = true, focusUrl = url)
        }
    }

    private fun focusItemAt(idx: Int) {
        if (section == Section.TV) { setLiveLevel(LiveLevel.GUIDE); liveGrid.focus(idx); return }
        if (vodMode()) {
            if (idx !in itemAdapter.items.indices) return
            setVodLevel(LiveLevel.GUIDE)
            val holder = itemsView.findViewHolderForAdapterPosition(idx)
            if (!itemsView.isLayoutRequested && holder?.itemView?.isLaidOut == true && holder.itemView.requestFocus()) return
            itemsView.scrollToPosition(idx)
            itemsView.doOnNextLayout { itemsView.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() }
            itemsView.requestLayout()
            return
        }
        (itemsView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(idx, 0)
        itemsView.post { itemsView.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() }
    }

    // ---------------- Navigation rail ----------------

    private fun buildNav(container: LinearLayout, portrait: Boolean) {
        for (s in Section.entries) {
            val tv = TextView(this, null, 0, R.style.NavItem).apply {
                text = s.label
                id = View.generateViewId()
                layoutParams = LinearLayout.LayoutParams(
                    if (portrait) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = 2; marginEnd = if (portrait) 4 else 0 }
                setOnClickListener { onNav(s) }
            }
            navViews[s] = tv
            container.addView(tv)
        }
        // Keep vertical rail focus from escaping into the group list at either end.
        if (!portrait) {
            navViews.getValue(Section.entries.first()).let { it.nextFocusUpId = it.id }
            navViews.getValue(Section.entries.last()).let { it.nextFocusDownId = it.id }
        }
    }

    private fun onNav(s: Section) {
        liveGrid.cancelPendingFocus()
        explicitGuideInputGeneration = null
        if (pendingGuide != null || intent.hasExtra(EXTRA_GUIDE_CHANNEL)) {
            pendingGuide = null
            clearGuideRequest()
            ++explicitGuideGeneration
        }
        when (s) {
            Section.TV -> if (tvLevels() && groupEntries.isNotEmpty() && loadJob?.isActive != true) showCategories()
                else showSection(s, requestFocus = true)
            // The destination owns the parental gate, including restoration and foreground re-entry.
            Section.PLAYLISTS -> startActivity(Intent(this, PlaylistsActivity::class.java))
            Section.SETTINGS -> if (app.settings.isSettingsLocked()) CustomerSettingsPanel.show(this, playlist?.id ?: 0L) else unlockSettings()
            Section.ADMIN -> unlockSettings()
            Section.ABOUT -> startActivity(Intent(this, AboutActivity::class.java))
            else -> showSection(s, requestFocus = true)
        }
    }

    /** Settings authenticates its own visit before showing protected values, including after process recreation. */
    private fun unlockSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun updateSettingsLabel() {
        navViews[Section.SETTINGS]?.text = "Settings"
        navViews[Section.ADMIN]?.text = "Unlock Settings"
        navViews[Section.ADMIN]?.visibility = if (app.settings.isSettingsLocked()) View.VISIBLE else View.GONE
    }

    private fun openLocked(locked: Boolean, reason: String, target: Class<*>) {
        val go = { startActivity(Intent(this, target)) }
        if (locked) Dialogs.requirePin(this, reason) { go() } else go()
    }

    // ---------------- Sections ----------------

    private fun showSection(s: Section, requestFocus: Boolean = false) {
        listLoadGeneration++
        groupSelectionGeneration++
        if (section == Section.TV) {
            if (s != Section.TV) rememberLiveListing()
            else if (pendingGuide == null && !returningFromPreviewPlayer) rememberLiveListing(capturePreview = false)
        }
        previewReturnJob?.cancel()
        pendingCategoryFocus?.cancel()
        unfocusedCategoryEntryKey = null
        pendingLiveListingFocus = null
        if (section == Section.TV && s != Section.TV) detachPreview()
        handler.removeCallbacks(loadFocusedGroup)
        loadedGroup = -1
        section = s
        if (s != Section.TV) setLiveLevel(LiveLevel.MENU)
        if (!portrait) {
            navRail?.visibility = View.VISIBLE
            sizeContentColumn()
        }
        vodLevel = LiveLevel.MENU
        vodHeader.visibility = if (vodMode()) View.VISIBLE else View.GONE
        if (!vodMode()) {
            vodHeaderItem = null
            val pageVisibility = if (s == Section.TV && liveLevel != LiveLevel.MENU) View.GONE else View.VISIBLE
            title.visibility = pageVisibility
            status.visibility = pageVisibility
            val bottom = (24 * resources.displayMetrics.density).roundToInt()
            if (itemsView.paddingBottom != bottom) itemsView.setPadding(itemsView.paddingLeft, itemsView.paddingTop, itemsView.paddingRight, bottom)
        } else scheduleVodLayout()
        itemAdapter.posterMode = vodMode()
        val wantsGrid = vodMode()
        if (wantsGrid && itemsView.layoutManager !is GridLayoutManager) itemsView.layoutManager = GridLayoutManager(this, 2)
        else if (!wantsGrid && itemsView.layoutManager is GridLayoutManager) itemsView.layoutManager = LinearLayoutManager(this)
        if (s == Section.TV && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) attachPreview()
        val desiredAdapter = if (s == Section.TV) liveGrid.adapter else itemAdapter
        if (itemsView.adapter !== desiredAdapter) itemsView.adapter = desiredAdapter
        navViews.forEach { (k, v) -> v.isActivated = k == s }
        title.text = s.label
        searchBox.visibility = if (s == Section.SEARCH) View.VISIBLE else View.GONE
        status.text = ""
        if (vodMode()) showVodSelection(null)
        val p = playlist
        liveHeader.visibility = if (s == Section.TV && p != null) View.VISIBLE else View.GONE
        liveTimeline.visibility = if (s == Section.TV && p != null) View.VISIBLE else View.GONE
        if (p == null) {
            groupsView.visibility = View.GONE
            itemAdapter.submit(emptyList(), emptySet())
            showState(
                "Welcome to ${Branding.displayName(this)}.\n\nAdd your IPTV provider's playlist (M3U URL or Xtream Codes login) to start watching.\n\n" +
                    Branding.freeNotice(this),
                progress = false, action = "Add playlist",
            ) { openLocked(app.settings.isPlaylistsLocked(), "Playlists are locked", PlaylistEditActivity::class.java) }
            if (requestFocus) stateAction.requestFocus()
            return
        }
        when (s) {
            Section.TV -> loadGroups(p, ItemKind.LIVE, "All channels", requestFocus)
            Section.MOVIES -> loadGroups(p, ItemKind.MOVIE, "All movies", requestFocus)
            Section.SHOWS -> if (p.type == SourceType.M3U) loadGroups(p, ItemKind.EPISODE, null, requestFocus)
                else loadGroups(p, ItemKind.SERIES, "All shows", requestFocus)
            Section.FAVORITES -> { groupsView.visibility = View.GONE; loadItems(requestFocus) { app.repo.favorites(p.id) } }
            Section.HISTORY -> { groupsView.visibility = View.GONE; loadItems(requestFocus) { app.repo.history(p.id) } }
            Section.RECORDINGS -> { groupsView.visibility = View.GONE; loadItems(requestFocus) { recordingRows() } }
            Section.SEARCH -> {
                groupsView.visibility = View.GONE
                itemAdapter.submit(emptyList(), emptySet())
                // Re-entering Search keeps the typed query, so show its results rather than the empty-query hint.
                val query = searchBox.text.toString()
                if (query.trim().length >= 2) scheduleSearch(query, 0) else showState(SEARCH_HINT, progress = false)
                if (requestFocus) searchBox.requestFocus()
            }
            else -> Unit
        }
        if (s == Section.TV) restoreLivePreview()
    }

    private fun loadGroups(p: Playlist, kind: ItemKind, allLabel: String?, requestFocus: Boolean) {
        val requestInput = userInputGeneration
        val returningFullscreen = returningFromPreviewPlayer
        val requestGeneration = ++listLoadGeneration
        val requestSource = app.repo.sourceIdentity(p)
        val targetSection = section
        groupsView.visibility = View.VISIBLE
        loadJob?.cancel()
        showState("Loading…", progress = true)
        loadJob = lifecycleScope.launch {
            val groups = withContext(Dispatchers.IO) { app.repo.groups(p.id, kind) }
            if (requestGeneration != listLoadGeneration) return@launch
            if (section != targetSection || playlist?.id != p.id) return@launch
            if (app.repo.playlist(p.id)?.let(app.repo::sourceIdentity) != requestSource) {
                if (pendingGuidePlaylistId == p.id) pendingGuide = null
                clearGuideRequest()
                showState("The playlist changed. Reopen the guide or category.", progress = false)
                return@launch
            }
            val s = app.settings
            val entries = ArrayList<GroupEntry>()
            entries.add(GroupEntry(GroupInfo("Favorites", -1), SPECIAL_FAV))
            if (kind != ItemKind.LIVE) {
                entries.add(GroupEntry(GroupInfo("Continue watching", -1), SPECIAL_CONTINUE))
                entries.add(GroupEntry(GroupInfo("History", -1), SPECIAL_HISTORY))
            }
            val visible = groups.filter { !s.isGroupHidden(it.name) }
            if (allLabel != null) entries.add(GroupEntry(GroupInfo(allLabel, visible.sumOf { it.count }), SPECIAL_ALL))
            visible.forEach { entries.add(GroupEntry(it)) }
            groupEntries = entries
            val guide = pendingGuide.takeIf { kind == ItemKind.LIVE && pendingGuidePlaylistId == p.id }
            if (guide != null) {
                pendingGuide = null
                if (pendingGuideSourceIdentity != requestSource) {
                    clearGuideRequest()
                    showState("The playlist changed. Reopen the guide.", progress = false)
                    return@launch
                }
                lastSection = section
                selectGroup(guideGroupPos(guide.first), focusItems = true, focusUrl = guide.second, onCancel = {
                    explicitGuideInputGeneration = null
                    clearGuideRequest()
                    val fallback = groupEntries.indexOfFirst { it.special == SPECIAL_ALL }
                        .takeIf { it >= 0 } ?: groupEntries.indexOfFirst { it.special == SPECIAL_FAV }
                    selectGroup(fallback, focusItems = false)
                    groupsView.post { focusGroups() }
                })
                return@launch
            }
            val initial = if (kind == ItemKind.LIVE && allLabel != null) 1 else entries.indexOfFirst { it.special == null }.coerceAtLeast(0)
            val remembered = liveListingReturn?.takeIf {
                kind == ItemKind.LIVE && !returningFullscreen && it.matches(p.id, requestSource)
            }
            val restoredGroup = if (vodMode()) entries.indexOfFirst { groupKey(it) == vodGroups[section] }.takeIf { it >= 0 }
                else remembered?.categoryIndex(entries.map(::groupKey))?.takeIf { it >= 0 }
            val destination = restoredGroup ?: if (remembered != null || (kind == ItemKind.LIVE && !returningFullscreen)) initial
                else if (section == lastSection && selectedGroup in entries.indices) selectedGroup else initial
            pendingLiveListingFocus = remembered?.let { saved ->
                entries.getOrNull(destination)?.let { saved.copy(categoryKey = groupKey(it)) }
            }
            selectGroup(destination, focusItems = false, focusUrl = remembered?.focusedUrl,
                restoreLiveFocus = remembered != null, onCancel = {
                if (section == targetSection && playlist?.id == p.id) {
                    val fallback = groupEntries.indexOfFirst { it.special == SPECIAL_ALL }
                        .takeIf { it >= 0 } ?: groupEntries.indexOfFirst { it.special == SPECIAL_FAV }
                    selectGroup(fallback, focusItems = false)
                    groupsView.post { focusGroups() }
                }
            })
            lastSection = section
            if (requestFocus && !(vodMode() && restoreVodGrid)) groupsView.post {
                if (kind != ItemKind.LIVE || (section == targetSection && playlist?.id == p.id &&
                    userInputGeneration == requestInput)) focusGroups()
            }
        }
    }

    private var lastSection: Section? = null

    private fun currentKind(): ItemKind = when (section) {
        Section.MOVIES -> ItemKind.MOVIE
        Section.SHOWS -> if (playlist?.type == SourceType.M3U) ItemKind.EPISODE else ItemKind.SERIES
        else -> ItemKind.LIVE
    }

    private fun selectGroup(pos: Int, focusItems: Boolean, focusUrl: String? = null, restoreLiveFocus: Boolean = false, onCancel: (() -> Unit)? = null) {
        val p = playlist ?: return
        val requestSource = app.repo.sourceIdentity(p)
        val entry = groupEntries.getOrNull(pos) ?: return
        val selectionGeneration = ++groupSelectionGeneration
        val targetSection = section
        val restrictionStamp = app.settings.restrictionStamp()
        val selectedKey = groupKey(entry)
        val doSelect = select@ {
            // A PIN dialog can outlive a provider reorder or navigation change. Resolve
            // its original category by identity; its old position grants no permission.
            val currentPosition = groupEntries.indexOfFirst { groupKey(it) == selectedKey }
            if (selectionGeneration != groupSelectionGeneration || section != targetSection || playlist?.id != p.id ||
                app.repo.playlist(p.id)?.let(app.repo::sourceIdentity) != requestSource ||
                restrictionStamp != app.settings.restrictionStamp() || currentPosition < 0 ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@select
            selectedGroup = currentPosition
            if (!restoreLiveFocus) pendingLiveListingFocus = null
            if (vodMode()) vodGroups[section] = groupKey(entry)
            loadedGroup = currentPosition
            val locks = if (app.settings.hasPin()) app.settings.lockedGroups else emptySet()
            if (groupAdapter.itemCount == groupEntries.size && groupAdapter.locked == locks) groupAdapter.select(currentPosition)
            else groupAdapter.submit(groupEntries.map { it.info }, currentPosition, locks)
            if (section == Section.TV) title.text = "${Section.TV.label}  ·  ${entry.info.name}"
            val kind = currentKind()
            val m3uShows = kind == ItemKind.EPISODE
            loadItems(focusItems, focusUrl, restoreLiveFocus) {
                val list = when (entry.special) {
                    SPECIAL_FAV -> app.repo.favorites(p.id, kind)
                    SPECIAL_CONTINUE -> app.repo.continueWatching(p.id, kind)
                    SPECIAL_HISTORY -> app.repo.history(p.id).filter { it.kind == kind || (kind == ItemKind.SERIES && it.kind == ItemKind.EPISODE) }
                    SPECIAL_ALL -> app.repo.items(p.id, kind, null)
                    else -> app.repo.items(p.id, kind, entry.info.name)
                }
                if (m3uShows && entry.special == null) SeriesNames.groupEpisodes(list) else list
            }
        }
        if (entry.special == null && app.settings.isGroupLocked(entry.info.name)) {
            Dialogs.requirePin(this, "\"${entry.info.name}\" is locked", onCancel = onCancel) { doSelect() }
        } else doSelect()
    }

    private fun loadItems(requestFocus: Boolean, focusUrl: String? = null, restoreLiveFocus: Boolean = false, query: () -> List<MediaItem>) {
        val p = playlist ?: return
        val requestSource = app.repo.sourceIdentity(p)
        val requestGeneration = ++listLoadGeneration
        val targetSection = section
        val hadListFocus = currentFocus?.let { isInside(it, itemsView) } == true
        val isVod = vodMode()
        val saved = if (isVod) vodSelections[vodCategoryKey()] else null
        loadJob?.cancel()
        showState("Loading…", progress = true)
        loadJob = lifecycleScope.launch {
            val (items, favs, at) = withContext(Dispatchers.IO) {
                val list = app.repo.withWatchProgress(query().filter { !app.settings.isGroupHidden(it.group) })
                val position = focusUrl?.let { u ->
                    if (targetSection == Section.TV) LiveListingReturn.focusedIndex(list, p.id, u)
                    else list.indexOfFirst { it.url == u }
                }?.takeIf { it >= 0 }
                    ?: if (isVod) VodGridPolicy.restore(list, saved?.key, saved?.position ?: 0).coerceAtLeast(0) else 0
                Triple(list, app.repo.favorites(p.id).map { it.url }.toHashSet(), position)
            }
            if (requestGeneration != listLoadGeneration) return@launch
            if (section != targetSection || playlist?.id != p.id) return@launch
            if (app.repo.playlist(p.id)?.let(app.repo::sourceIdentity) != requestSource) {
                clearGuideRequest()
                showState("The playlist changed. Reopen the guide or category.", progress = false)
                return@launch
            }
            if (targetSection == Section.TV && !restoreLiveFocus && focusUrl != null && items.none { it.url == focusUrl }) {
                clearGuideRequest()
                showState("This channel is no longer available from its playlist.", progress = false)
                return@launch
            }
            if (targetSection == Section.TV && focusUrl != null &&
                intent.getStringExtra(EXTRA_GUIDE_CHANNEL) == focusUrl &&
                intent.getLongExtra(EXTRA_GUIDE_PLAYLIST, 0L) == p.id) {
                handler.removeCallbacks(loadFocusedGroup)
                clearGuideRequest()
            }
            itemAdapter.submit(items, favs)
            if (section == Section.TV) liveGrid.submit(items, favs, at)
            (itemsView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(at, 0)
            status.text = "${items.size} items"
            if (vodMode()) showVodSelection(items.getOrNull(at), at)
            if (items.isEmpty()) showState(emptyText(), progress = false) else hideState()
            // An emptied list (e.g. the last favorite removed) would drop focus onto the first rail item.
            if (items.isEmpty() && (hadListFocus || currentFocus == null)) {
                if (tvLevels() && groupEntries.isNotEmpty()) showCategories() else navViews[section]?.requestFocus()
            }
            if ((requestFocus || (vodMode() && restoreVodGrid)) && items.isNotEmpty()) {
                restoreVodGrid = false
                focusItemAt(at)
            }
        }
    }

    /** Reloads the Recordings list (statuses and sizes change in the background) while keeping the D-pad focus on the same row. */
    private fun refreshRecordingsInPlace() {
        if (section != Section.RECORDINGS) return
        val requestGeneration = ++listLoadGeneration
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) { recordingRows() }
            if (requestGeneration != listLoadGeneration || section != Section.RECORDINGS) return@launch
            val focus = currentFocus
            val keepListFocus = focus?.let { isInside(it, itemsView) } == true
            val focused = focus?.let { itemsView.findContainingViewHolder(it)?.bindingAdapterPosition }
                ?: RecyclerView.NO_POSITION
            val focusedUrl = itemAdapter.items.getOrNull(focused)?.url
            val inputGeneration = userInputGeneration
            itemAdapter.submit(rows, emptySet())
            status.text = "${rows.size} items"
            if (rows.isEmpty()) {
                showState(emptyText(), progress = false)
                if (keepListFocus || focus == null) navViews[section]?.requestFocus()
                return@launch
            }
            hideState()
            if (keepListFocus) {
                val pos = focusedUrl?.let { url -> rows.indexOfFirst { it.url == url }.takeIf { it >= 0 } }
                    ?: focused.coerceIn(0, rows.size - 1)
                itemsView.doOnNextLayout {
                    val eligible = section == Section.RECORDINGS && itemAdapter.items === rows &&
                        userInputGeneration == inputGeneration && window.decorView.hasWindowFocus()
                    val target = itemsView.findViewHolderForAdapterPosition(pos)?.itemView
                    if (eligible) target?.requestFocus()
                }
                itemsView.scrollToPosition(pos)
                itemsView.requestLayout()
            }
        }
    }

    internal fun onRecordingFinished() {
        refreshRecordingsInPlace()
    }

    /** Public guide preference dialogs do not pause/resume Main or retune its stream. */
    internal fun onGuidePreferencesChanged() {
        if (app.isTrustedBuild && ::liveGrid.isInitialized) liveGrid.refreshSettings()
    }

    private fun emptyText() = when (section) {
        Section.FAVORITES -> "No favorites yet. Press MENU (or long-press OK) on a channel or movie and choose \"Add to favorites\"."
        Section.HISTORY -> "Nothing watched yet."
        Section.RECORDINGS -> "No recordings or reminders.\n\nIn TV, open a category's guide and press MENU (or long-press OK) on a program to record it or set a reminder. " +
            "Recordings are saved on this device."
        Section.SEARCH -> "No results."
        else -> if ((playlist?.lastUpdated ?: 0L) == 0L) "This playlist has not been loaded yet. Open Playlists and refresh it." else "This group is empty."
    }

    // ---------------- Search ----------------

    private fun setupSearch() {
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) { scheduleSearch(s?.toString().orEmpty(), 450) }
        })
        searchBox.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                scheduleSearch(searchBox.text.toString(), 0, focusResults = true)
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchBox.windowToken, 0)
                true
            } else false
        }
    }

    private fun scheduleSearch(text: String, delayMs: Long, focusResults: Boolean = false) {
        val p = playlist ?: return
        searchJob?.cancel()
        searchJob = lifecycleScope.launch {
            delay(delayMs)
            if (text.trim().length < 2) {
                itemAdapter.submit(emptyList(), emptySet()); status.text = ""
                showState(SEARCH_HINT, progress = false)
                return@launch
            }
            val (res, favs) = withContext(Dispatchers.IO) {
                val names = app.repo.search(p.id, text, listOf(ItemKind.LIVE, ItemKind.MOVIE, ItemKind.SERIES, ItemKind.EPISODE))
                val progs = app.repo.searchPrograms(p.id, text)
                val seen = names.map { it.url }.toHashSet()
                val all = (names + progs.filter { it.url !in seen })
                    .filter { !app.settings.isGroupHidden(it.group) }
                all to app.repo.favorites(p.id).map { it.url }.toHashSet()
            }
            itemAdapter.submit(res, favs)
            status.text = "${res.size} results"
            if (res.isEmpty()) showState("No results for \"${text.trim()}\".", progress = false) else {
                hideState()
                if (focusResults) focusItemAt(0)
            }
        }
    }

    // ---------------- Options ----------------

    private fun itemOptions(item: MediaItem) {
        val opts = itemOptionList(item)
        Dialogs.choose(this, item.name, opts.map { it.first }) { opts[it].second() }
    }

    private fun itemOptionList(item: MediaItem): ArrayList<Pair<String, () -> Unit>> {
        val opts = ArrayList<Pair<String, () -> Unit>>()
        val isPseudoSeries = item.url.startsWith(SeriesNames.M3U_SERIES_PREFIX)
        if (!isPseudoSeries) {
            val fav = item.url in itemAdapter.favorites
            opts.add((if (fav) "Remove from favorites" else "Add to favorites") to {
                app.repo.setFavorite(item, !fav)
                itemAdapter.favorites = if (fav) itemAdapter.favorites - item.url else itemAdapter.favorites + item.url
                if (section == Section.FAVORITES || groupEntries.getOrNull(selectedGroup)?.special == SPECIAL_FAV) showSection(section)
                else if (section == Section.TV) liveGrid.setFavorites(itemAdapter.favorites)
                else itemAdapter.notifyItemRangeChanged(0, itemAdapter.itemCount)
            })
        }
        if (item.kind == ItemKind.LIVE) {
            if (section != Section.TV) opts.add("Show in TV guide" to { openGuide(item.group, item.url) })
            opts.add("Record channel now" to {
                val now = System.currentTimeMillis()
                val shift = app.settings.epgShiftHours * 3_600_000L
                val cur = app.repo.nowAndNext(item.playlistId, item.tvgId, now - shift).firstOrNull { it.start <= now - shift }
                    ?.let { it.copy(start = it.start + shift, end = it.end + shift) }
                Scheduler.recordNow(this, item, cur)
            })
        }
        if (com.youriptv.app.data.WatchPolicy.supports(item)) {
            val state = app.repo.watchProgress(item)
            val change: (() -> Unit) -> Unit = { action ->
                if (app.settings.isGroupLocked(item.group)) Dialogs.requirePin(this, "Change watch progress") { action(); showSection(section) }
                else { action(); showSection(section) }
            }
            opts.add((if (state?.completed == true) "Mark unwatched" else "Mark watched") to {
                change { app.repo.markWatched(item, state?.completed != true) }
            })
            opts.add("Clear progress" to { change { app.repo.clearWatchProgress(item) } })
        }
        if (item.kind != ItemKind.SERIES) opts.add("Open in external player" to {
            // The external app receives the stream URL, so a locked group needs the parental PIN first.
            if (app.settings.isGroupLocked(item.group)) Dialogs.requirePin(this, "\"${item.group}\" is locked") { Nav.externalPlayer(this, item.url, item.name) }
            else Nav.externalPlayer(this, item.url, item.name)
        })
        opts.add((if (item.group in app.settings.lockedGroups && app.settings.hasPin()) "Unlock group \"${item.group}\"" else "Lock group \"${item.group}\"") to {
            toggleLock(item.group)
        })
        if (section == Section.HISTORY) opts.add("Clear watch history" to {
            Dialogs.confirm(this, "Clear history", "Remove all watch history and resume positions for this playlist?") {
                playlist?.let { app.repo.clearHistory(it.id) }; showSection(Section.HISTORY)
            }
        })
        return opts
    }

    private fun groupOptions(entry: GroupEntry, g: GroupInfo) {
        if (entry.special != null) return
        val locked = app.settings.isGroupLocked(g.name)
        val opts = arrayListOf(if (locked) "Unlock group" else "Lock group (parental PIN)")
        Dialogs.choose(this, g.name, opts) { toggleLock(g.name) }
    }

    private fun toggleLock(group: String) {
        val s = app.settings
        val apply = {
            s.lockedGroups = if (s.isGroupLocked(group)) s.lockedGroups - group else s.lockedGroups + group
            shownStamp = s.restrictionStamp()
            showSection(section)
        }
        if (!s.hasPin()) {
            Dialogs.toast(this, "Create a parental PIN to lock groups")
            Dialogs.createPin(this, PinKind.PARENTAL) { apply() }
        } else Dialogs.requirePin(this, "change group lock") { apply() }
    }

    // ---------------- Recordings & reminders ----------------

    @Volatile private var reminderRows: List<Reminder> = emptyList()

    private fun recordingRows(): List<MediaItem> {
        val rows = ArrayList<MediaItem>()
        val s = app.settings
        // Recordings and reminders follow the parental rules of the channel they came from.
        val hidden = { pid: Long, url: String -> app.repo.itemByUrl(pid, url)?.let { s.isGroupHidden(it.group) } == true }
        for (r in app.repo.recordings()) {
            if (hidden(r.playlistId, r.channelUrl)) continue
            val size = android.text.format.Formatter.formatShortFileSize(this, r.bytes)
            val sub = when (r.status) {
                RecordingStatus.RECORDING -> "${Scheduler.REC_MARK} Recording now · ${r.channelName} · until ${Format.time(r.end)} · $size"
                RecordingStatus.SCHEDULED -> "Scheduled · ${r.channelName} · ${Format.dayTime(r.start)} – ${Format.time(r.end)}"
                RecordingStatus.DONE -> "${r.channelName} · ${Format.dayTime(r.start)} · $size" + if (r.error.isNotBlank()) " · ${r.error}" else ""
                RecordingStatus.FAILED -> "Failed · ${r.channelName} · ${r.error}"
                RecordingStatus.MISSED -> "Missed · ${r.channelName} · ${Format.dayTime(r.start)}"
            }
            rows.add(MediaItem(playlistId = r.playlistId, kind = ItemKind.MOVIE, name = r.title.ifBlank { r.channelName }, group = sub, url = "rec:${r.id}", isLocal = true))
        }
        val rems = app.repo.reminders().filter { !hidden(it.playlistId, it.channelUrl) }
        reminderRows = rems
        rems.forEachIndexed { i, r ->
            rows.add(MediaItem(playlistId = r.playlistId, kind = ItemKind.MOVIE, name = "${Scheduler.REMINDER_MARK} ${r.title}",
                group = "Reminder · ${r.channelName} · ${Format.dayTime(r.start)}", url = "rem:$i", isLocal = true))
        }
        return rows
    }

    private fun recordingOf(item: MediaItem) = item.url.removePrefix("rec:").toLongOrNull()?.takeIf { item.url.startsWith("rec:") }?.let { app.repo.recording(it) }
    private fun reminderOf(item: MediaItem) = item.url.removePrefix("rem:").toIntOrNull()?.takeIf { item.url.startsWith("rem:") }?.let { reminderRows.getOrNull(it) }

    private fun recordingClick(item: MediaItem) {
        val r = recordingOf(item)
        if (r != null && (r.status == RecordingStatus.DONE || r.status == RecordingStatus.RECORDING) && File(r.file).exists()) playRecording(r)
        else recordingOptions(item)
    }

    private fun playRecording(r: Recording) {
        val file = File(r.file)
        // A recording of a locked channel keeps that channel's group, so the player enforces the same parental lock.
        val source = app.repo.itemByUrl(r.playlistId, r.channelUrl)?.group
        val locked = source != null && app.settings.isGroupLocked(source)
        val local = MediaItem(
            playlistId = r.playlistId, kind = ItemKind.MOVIE, name = r.title.ifBlank { r.channelName },
            group = if (locked) source!! else "${Scheduler.REC_MARK} Recording · ${r.channelName}",
            url = android.net.Uri.fromFile(file).toString(), isLocal = true,
        )
        if (locked) Dialogs.requirePin(this, "\"$source\" is locked") { Nav.play(this, listOf(local), 0, unlockedGroup = source) }
        else Nav.play(this, listOf(local), 0)
    }

    private fun recordingOptions(item: MediaItem) {
        val opts = ArrayList<Pair<String, () -> Unit>>()
        val r = recordingOf(item)
        val rem = reminderOf(item)
        val reload = { refreshRecordingsInPlace() }
        if (r != null) {
            val hasFile = r.file.isNotBlank() && File(r.file).exists()
            when (r.status) {
                RecordingStatus.RECORDING -> {
                    if (hasFile) opts.add("Play (recorded so far)" to { playRecording(r) })
                    opts.add("Stop recording" to { Recorder.stop(r.id); Dialogs.toast(this, "Stopping recording…") })
                }
                RecordingStatus.SCHEDULED -> opts.add("Cancel scheduled recording" to { app.repo.deleteRecording(r.id); reload() })
                else -> {
                    if (hasFile) opts.add("Play" to { playRecording(r) })
                    opts.add((if (hasFile) "Delete recording" else "Remove from list") to {
                        Dialogs.confirm(this, "Delete recording", "Delete \"${item.name}\" from this device?") {
                            if (r.file.isNotBlank()) File(r.file).delete()
                            app.repo.deleteRecording(r.id); reload()
                        }
                    })
                }
            }
        } else if (rem != null) {
            opts.add("Watch ${rem.channelName}" to { Scheduler.watch(this, rem.playlistId, rem.channelUrl) })
            opts.add("Cancel reminder" to { app.repo.deleteReminder(rem.playlistId, rem.channelUrl, rem.start); reload() })
        }
        if (opts.isEmpty()) return
        Dialogs.choose(this, item.name, opts.map { it.first }) { opts[it].second() }
    }

    // ---------------- Startup behaviour ----------------

    private fun maybeResumeLastChannel(p: Playlist) {
        if (!pendingResume) return
        pendingResume = false
        val guideGeneration = explicitGuideGeneration
        val activeAtStart = app.settings.activePlaylistId
        val url = app.settings.lastChannelUrl
        val rememberedPlaylist = app.settings.lastLivePlaylistId
        if (url.isBlank() || !app.settings.resumeLastChannel) return
        lifecycleScope.launch {
            val target = withContext(Dispatchers.IO) {
                val sources = if (rememberedPlaylist > 0) listOfNotNull(app.repo.playlist(rememberedPlaylist))
                    else listOf(p) + app.repo.playlists().filter { it.id != p.id }
                for (source in sources) {
                    val item = app.repo.itemByUrl(source.id, url) ?: continue
                    if (!StartupPlaybackPolicy.matches(item, url, rememberedPlaylist) ||
                        app.settings.isGroupHidden(item.group) || app.settings.isGroupLocked(item.group)) continue
                    val queue = app.repo.items(source.id, ItemKind.LIVE, item.group)
                    val index = queue.indexOfFirst { it.url == url }
                    if (index >= 0) return@withContext Triple(source, queue, index)
                }
                null
            } ?: return@launch
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || isFinishing ||
                guideGeneration != explicitGuideGeneration || activeAtStart != app.settings.activePlaylistId ||
                !app.settings.resumeLastChannel || app.settings.lastChannelUrl != url ||
                app.settings.lastLivePlaylistId != rememberedPlaylist) return@launch
            app.settings.activePlaylistId = target.first.id
            revealAfterResume = true
            Nav.play(this@MainActivity, target.second, target.third)
        }
    }

    private fun observeRefreshes() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.refreshCoordinator.states.collect { states ->
                        val update = states[playlist?.id] ?: return@collect
                        if (update.busy) status.text = update.message
                        else update.lastResult?.let { status.text = it.message }
                    }
                }
                launch {
                    app.refreshCoordinator.generations.collect { generations ->
                        val id = playlist?.id ?: return@collect
                        if (generations[id] == null) return@collect
                        while (playlist?.id == id) {
                            val generation = app.refreshCoordinator.generations.value[id] ?: break
                            val previous = observedRefreshGenerations[id]
                            if (previous == generation) break
                            // Complete any ordinary navigation read before publishing committed rows.
                            // A new navigation read during our own IO invalidates its publication token.
                            while (loadJob?.isActive == true) loadJob?.join()
                            val fresh = withContext(Dispatchers.IO) { app.repo.playlist(id) } ?: break
                            if (playlist?.id != id) break
                            playlist = fresh
                            val applied = if (previous?.catalog != generation.catalog) refreshCatalogInPlace(fresh, generation)
                                else if (section == Section.TV) refreshGuideInPlace(id, generation) else true
                            // A discarded read is retried for the current visible selection. It must
                            // not consume the generation and leave that selection stale indefinitely.
                            if (applied) observedRefreshGenerations[id] = generation
                        }
                    }
                }
            }
        }
    }

    /** Publish fresh rows without changing the live session, guide time or current navigation. */
    private suspend fun refreshCatalogInPlace(p: Playlist, generation: RefreshGeneration): Boolean {
        val targetSection = section
        if (targetSection == Section.RECORDINGS || targetSection == Section.SEARCH) {
            if (targetSection == Section.SEARCH) scheduleSearch(searchBox.text.toString(), 0)
            return true
        }
        val grouped = targetSection in setOf(Section.TV, Section.MOVIES, Section.SHOWS)
        val entry = if (grouped) groupEntries.getOrNull(selectedGroup) else null
        if (grouped && entry == null) return true
        val entryKey = entry?.let(::groupKey)
        val token = catalogViewToken()
        val keepLockedPlaceholder = entry?.special == null && entry != null &&
            app.settings.isGroupLocked(entry.info.name) &&
            (loadedGroup != selectedGroup || shownStamp != app.settings.restrictionStamp())
        val kind = currentKind()
        val data = withContext(Dispatchers.IO) {
            val groups = app.repo.groups(p.id, kind).filter { !app.settings.isGroupHidden(it.name) }
            // Refreshing data cannot authorize a locked category that is waiting for its PIN.
            val rows = if (keepLockedPlaceholder) emptyList() else when (targetSection) {
                Section.FAVORITES -> app.repo.favorites(p.id)
                Section.HISTORY -> app.repo.history(p.id)
                else -> when (entry?.special) {
                    SPECIAL_FAV -> app.repo.favorites(p.id, kind)
                    SPECIAL_CONTINUE -> app.repo.continueWatching(p.id, kind)
                    SPECIAL_HISTORY -> app.repo.history(p.id).filter { it.kind == kind || (kind == ItemKind.SERIES && it.kind == ItemKind.EPISODE) }
                    SPECIAL_ALL -> app.repo.items(p.id, kind, null)
                    else -> app.repo.items(p.id, kind, entry?.info?.name)
                }
            }.filter { !app.settings.isGroupHidden(it.group) }
            val visible = if (kind == ItemKind.EPISODE && entry?.special == null) SeriesNames.groupEpisodes(rows) else rows
            Triple(groups, app.repo.withWatchProgress(visible), app.repo.favorites(p.id).mapTo(HashSet()) { it.url })
        }
        if (!token.mayPublishInto(catalogViewToken()) ||
            app.refreshCoordinator.generations.value[p.id] != generation) return false
        val inputGeneration = userInputGeneration
        val layout = itemsView.layoutManager?.onSaveInstanceState()
        val groupLayout = groupsView.layoutManager?.onSaveInstanceState()
        val focusedView = currentFocus
        val listFocused = focusedView?.let { isInside(it, itemsView) } == true
        val focusedPosition = if (targetSection == Section.TV) liveGrid.focusedRow else
            focusedView?.let { itemsView.findContainingViewHolder(it)?.bindingAdapterPosition } ?: RecyclerView.NO_POSITION
        val focusedUrl = (if (targetSection == Section.TV) liveGrid.items else itemAdapter.items).getOrNull(focusedPosition)?.url
        if (entry != null) {
            val all = if (targetSection == Section.TV) "All channels" else if (kind == ItemKind.MOVIE) "All movies" else if (kind == ItemKind.SERIES) "All shows" else null
            val entries = buildList {
                add(GroupEntry(GroupInfo("Favorites", -1), SPECIAL_FAV))
                if (kind != ItemKind.LIVE) {
                    add(GroupEntry(GroupInfo("Continue watching", -1), SPECIAL_CONTINUE))
                    add(GroupEntry(GroupInfo("History", -1), SPECIAL_HISTORY))
                }
                if (all != null) add(GroupEntry(GroupInfo(all, data.first.sumOf { it.count }), SPECIAL_ALL))
                data.first.forEach { add(GroupEntry(it)) }
            }
            val next = entries.indexOfFirst { groupKey(it) == entryKey }
            groupEntries = entries
            if (next < 0) {
                // The provider removed the selected group. Choose an existing public
                // special category, then reread its rows instead of publishing old rows.
                selectedGroup = entries.indexOfFirst { it.special != null }.coerceAtLeast(0)
                loadedGroup = -1
                listLoadGeneration++
                groupAdapter.submit(entries.map { it.info }, selectedGroup, if (app.settings.hasPin()) app.settings.lockedGroups else emptySet())
                return false
            }
            selectedGroup = next
            loadedGroup = if (keepLockedPlaceholder) -1 else next
            groupAdapter.submit(entries.map { it.info }, next, if (app.settings.hasPin()) app.settings.lockedGroups else emptySet())
            groupsView.layoutManager?.onRestoreInstanceState(groupLayout)
            if (keepLockedPlaceholder) {
                showLockedGroup(next, entries[next])
                return true
            }
        }
        itemAdapter.submit(data.second, data.third)
        if (targetSection == Section.TV) {
            liveGrid.setFavorites(data.third)
            liveGrid.reloadCommitted(data.second)
        } else {
            itemsView.layoutManager?.onRestoreInstanceState(layout)
            if (vodMode()) showVodSelection(data.second.firstOrNull { it.url == focusedUrl })
        }
        if (data.second.isNotEmpty()) hideState() else showState(emptyText(), progress = false)
        if (listFocused && focusedUrl != null) {
            val position = data.second.indexOfFirst { it.url == focusedUrl }
            if (position >= 0) itemsView.doOnNextLayout {
                if (userInputGeneration == inputGeneration && section == targetSection && window.decorView.hasWindowFocus())
                    itemsView.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
        return true
    }

    private suspend fun refreshGuideInPlace(playlistId: Long, generation: RefreshGeneration): Boolean {
        val token = catalogViewToken()
        val rows = liveGrid.items
        val fresh = withContext(Dispatchers.IO) { app.repo.itemsByUrls(playlistId, rows.map { it.url }) }
        if (!token.mayPublishInto(catalogViewToken()) || section != Section.TV || liveGrid.items !== rows ||
            app.refreshCoordinator.generations.value[playlistId] != generation) return false
        liveGrid.reloadCommitted(rows.map { fresh[it.url] ?: it })
        return true
    }

    private fun catalogViewToken() = CatalogViewToken(playlist?.id ?: 0L, section.name,
        groupEntries.getOrNull(selectedGroup)?.let(::groupKey), listLoadGeneration, app.settings.restrictionStamp())

    // ---------------- Helpers ----------------

    private fun focusGroups() {
        if (section == Section.TV) setLiveLevel(LiveLevel.CATEGORIES)
        if (vodMode()) setVodLevel(LiveLevel.CATEGORIES)
        focusGroupAt(selectedGroup)
    }

    private fun isInside(v: View, parent: View): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur === parent) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun showState(text: String, progress: Boolean, action: String? = null, onAction: (() -> Unit)? = null) {
        stateBox.visibility = View.VISIBLE
        stateText.text = text
        stateProgress.visibility = if (progress) View.VISIBLE else View.GONE
        if (action != null) {
            stateAction.visibility = View.VISIBLE
            stateAction.text = action
            stateAction.setOnClickListener { onAction?.invoke() }
        } else stateAction.visibility = View.GONE
    }

    private fun hideState() { stateBox.visibility = View.GONE }

    companion object {
        private const val SPECIAL_FAV = "fav"
        private const val SPECIAL_ALL = "all"
        private const val SPECIAL_HISTORY = "history"
        private const val SPECIAL_CONTINUE = "continue"
        const val EXTRA_GUIDE_GROUP = "guide_group"
        const val EXTRA_GUIDE_PLAYLIST = "guide_playlist"
        const val EXTRA_GUIDE_SOURCE_IDENTITY = "guide_source_identity"
        const val EXTRA_GUIDE_CHANNEL = "guide_channel"
        const val SEARCH_HINT = "Type to search channel names, guide programs, movies, and series."
    }
}

/** A cached read can only publish into the exact view and authorization state that requested it. */
internal data class CatalogViewToken(
    val playlistId: Long,
    val section: String,
    val group: String?,
    val loadGeneration: Long,
    val restrictionStamp: Int,
) {
    fun mayPublishInto(current: CatalogViewToken): Boolean = this == current
}
