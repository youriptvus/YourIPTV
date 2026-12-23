package com.youriptv.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.core.widget.doAfterTextChanged
import com.youriptv.app.R
import com.youriptv.app.YourIptvApp
import com.youriptv.app.data.Playlist
import com.youriptv.app.data.SecureTransport
import com.youriptv.app.data.SourceType
import com.youriptv.app.data.XtreamUrls
import com.youriptv.app.distribution.DistributionHooks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared M3U / Xtream editor. A distribution may supply an adding-only preset. */
class PlaylistEditActivity : RemoteActivity() {

    private val app get() = YourIptvApp.instance
    private var editing: Playlist? = null
    private var type = SourceType.XTREAM
    private var busy = false
    private lateinit var editor: View
    private var editorVisit = 0L
    private val playlistId get() = intent.getLongExtra(EXTRA_ID, 0L)
    private val saveState by lazy { PlaylistEditorSaveState(playlistId) }
    private val authorization by lazy { PlaylistEditAuthorization(existingPlaylist = playlistId != 0L) }
    private val flow get() = app.settingsFlow
    private val editorRoute get() = SettingsFlowAuthorization.Route(SettingsFlowAuthorization.Destination.EDITOR, playlistId)
    private var inheritedSettings = false
    private var visitPolicy = -1L
    private var passwordVisible = false
    /** Set once the user has chosen to keep a get.php link with embedded login as a plain M3U playlist. */
    private var keepAsM3u = false
    private val preset get() = DistributionHooks.playlistPreset
    private var presetMode = false
    private var btnPreset: Button? = null

    private lateinit var name: EditText
    private lateinit var url: EditText
    private lateinit var user: EditText
    private lateinit var pass: EditText
    private lateinit var showPassword: Button
    private lateinit var epg: EditText
    private lateinit var ua: EditText
    private lateinit var status: TextView
    private lateinit var urlLabel: TextView
    private lateinit var xtreamFields: View
    private lateinit var btnXtream: Button
    private lateinit var btnM3u: Button
    private lateinit var btnSave: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_playlist_edit)
        editor = findViewById(android.R.id.content)
        // Provider credentials must never reappear from Android's saved view hierarchy before a PIN check.
        editor.isSaveFromParentEnabled = false
        editor.visibility = View.INVISIBLE
        findViewById<android.widget.TextView>(R.id.edit_free_notice).text = Branding.freeNotice(this)
        name = findViewById(R.id.f_name)
        url = findViewById(R.id.f_url)
        user = findViewById(R.id.f_user)
        pass = findViewById(R.id.f_pass)
        showPassword = findViewById(R.id.btn_password_visibility)
        showPassword.setOnClickListener {
            if (!busy && authorization.isAuthorized && !isFinishing && flow.isCurrentPolicy(visitPolicy) && (!inheritedSettings || flow.isAuthorized(this))) setPasswordVisible(!passwordVisible)
        }
        setPasswordVisible(false)
        epg = findViewById(R.id.f_epg)
        ua = findViewById(R.id.f_ua)
        status = findViewById(R.id.edit_status)
        urlLabel = findViewById(R.id.l_url)
        xtreamFields = findViewById(R.id.xtream_fields)
        btnXtream = findViewById(R.id.type_xtream)
        btnM3u = findViewById(R.id.type_m3u)
        btnSave = findViewById(R.id.btn_save)
        preset?.let { choice ->
            btnPreset = Button(this, null, 0, R.style.Button_Tv).apply {
                text = choice.title
                setOnClickListener { setType(SourceType.XTREAM, simplified = true) }
            }.also { (btnXtream.parent as ViewGroup).addView(it, 0) }
        }
        listOf(name, url, user, pass, epg, ua).forEach { field ->
            field.isSaveEnabled = false
            field.doAfterTextChanged { if (!busy) status.text = "" }
        }

        btnXtream.setOnClickListener { setType(SourceType.XTREAM) }
        btnM3u.setOnClickListener { setType(SourceType.M3U) }
        btnSave.setOnClickListener { save() }
        findViewById<Button>(R.id.btn_cancel).setOnClickListener { finish() }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(Bundle(savedInstanceState).apply { remove("android:viewHierarchyState") })
    }

    private fun loadAuthorizedPlaylist() {
        if (!authorization.isAuthorized || isFinishing || !flow.isCurrentPolicy(visitPolicy)) return
        if (inheritedSettings && !flow.isAuthorized(this)) return
        val id = playlistId
        editing = if (id != 0L) app.repo.playlist(id) else null
        if (id != 0L && editing == null) {
            Dialogs.toast(this, "This playlist no longer exists.")
            finish()
            return
        }
        editing?.let { p ->
            findViewById<TextView>(R.id.edit_title).text = "Edit playlist"
            name.setText(p.name); url.setText(p.url); user.setText(p.username); pass.setText(p.password)
            epg.setText(p.epgUrl); ua.setText(p.userAgent)
            type = p.type
        }
        // Existing preset profiles stay ordinary Xtream profiles with their original stored connection.
        btnPreset?.visibility = if (editing == null) View.VISIBLE else View.GONE
        setType(type, simplified = presetMode)
        setEditorBusy(busy)
        editor.visibility = View.VISIBLE
        (if (editing == null) btnXtream else name).requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        visitPolicy = flow.policyToken()
        val visit = authorization.beginVisit().also { editorVisit = it }
        inheritedSettings = flow.enter(this, editorRoute)
        if (!inheritedSettings) inheritedSettings = flow.authorizeWithoutPin(this, editorRoute)
        val afterParental = afterParental@{
            if (!flow.isCurrentPolicy(visitPolicy) || !authorization.allowParental(visit) || isFinishing) return@afterParental
            if (inheritedSettings) {
                if (!flow.isAuthorized(this)) return@afterParental
                if (app.settings.isPlaylistsLocked()) flow.allowParental(this)
                if (authorization.allowSettings(visit)) loadAuthorizedPlaylist()
            } else if (playlistId == 0L) loadAuthorizedPlaylist()
            else Dialogs.requireSettingsPin(this, "edit playlist connection", canUse = {
                authorization.isCurrent(visit) && flow.isCurrentPolicy(visitPolicy)
            }, onCancel = {
                if (authorization.isCurrent(visit)) finish()
            }) {
                if (isFinishing || !flow.isCurrentPolicy(visitPolicy) || !authorization.allowSettings(visit)) return@requireSettingsPin
                flow.authenticate(this, editorRoute)
                if (app.settings.isPlaylistsLocked()) flow.allowParental(this)
                inheritedSettings = true
                loadAuthorizedPlaylist()
            }
        }
        if (app.settings.isPlaylistsLocked() && !flow.hasParentalPermission(this)) {
            Dialogs.requirePin(this, "add or edit playlists", onCancel = {
                if (authorization.isCurrent(visit)) finish()
            }, onOk = afterParental)
        } else afterParental()
    }

    override fun onPause() {
        setPasswordVisible(false)
        flow.paused(this)
        authorization.endVisit()
        if (::editor.isInitialized) {
            editor.visibility = View.INVISIBLE
            if (playlistId != 0L || app.settings.isPlaylistsLocked()) {
                listOf(name, url, user, pass, epg, ua).forEach { it.text.clear() }
                editing = null
                keepAsM3u = false
                presetMode = false
                type = SourceType.XTREAM
                status.text = ""
                // Close a protected visit rather than retaining an old PIN dialog underneath a new one.
                if (!isChangingConfigurations) finish()
            }
        }
        super.onPause()
    }

    internal fun onSettingsPolicyChanged() {
        authorization.endVisit()
        setPasswordVisible(false)
        editor.visibility = View.INVISIBLE
        listOf(name, url, user, pass, epg, ua).forEach { it.text.clear() }
        finish()
    }

    override fun finish() {
        flow.returning(this)
        super.finish()
    }

    /** Transform the displayed characters only: never rewrite the password or its selection. */
    private fun setPasswordVisible(visible: Boolean) {
        passwordVisible = visible
        val start = pass.selectionStart
        val end = pass.selectionEnd
        pass.transformationMethod = if (visible) null else PasswordTransformationMethod.getInstance()
        if (start >= 0 && end >= 0) pass.setSelection(start.coerceAtMost(pass.length()), end.coerceAtMost(pass.length()))
        showPassword.text = if (visible) "Hide password" else "Show password"
        showPassword.contentDescription = showPassword.text
    }

    private fun setType(t: SourceType, simplified: Boolean = false) {
        if (busy) return
        status.text = ""
        setPasswordVisible(false)
        type = t
        presetMode = simplified && preset != null && editing == null && t == SourceType.XTREAM
        btnPreset?.isActivated = presetMode
        btnXtream.isActivated = t == SourceType.XTREAM && !presetMode
        btnM3u.isActivated = t == SourceType.M3U
        findViewById<View>(R.id.name_fields).visibility = if (presetMode) View.GONE else View.VISIBLE
        findViewById<View>(R.id.server_fields).visibility = if (presetMode) View.GONE else View.VISIBLE
        findViewById<View>(R.id.optional_fields).visibility = if (presetMode) View.GONE else View.VISIBLE
        xtreamFields.visibility = if (t == SourceType.XTREAM) View.VISIBLE else View.GONE
        urlLabel.text = if (t == SourceType.XTREAM) "Server URL (HTTP or HTTPS)" else "M3U / M3U Plus playlist URL (HTTP or HTTPS)"
        url.hint = if (t == SourceType.XTREAM) "http://provider.example:8080" else "http://provider.example/playlist.m3u"
    }

    private fun save() {
        if (busy || isFinishing || !authorization.isAuthorized || !flow.isCurrentPolicy(visitPolicy)) return
        if (inheritedSettings && !flow.isAuthorized(this)) return
        if (presetMode && editing == null) {
            val playlist = preset?.newPlaylist(user.text.toString(), pass.text.toString())
            if (playlist == null) { status.text = "Enter the username and password."; return }
            savePlaylist(playlist)
            return
        }
        var t = type
        var server = url.text.toString().trim()
        var username = user.text.toString().trim()
        var password = pass.text.toString()
        if (server.isEmpty()) { status.text = "Enter the ${if (t == SourceType.XTREAM) "server" else "playlist"} URL."; url.requestFocus(); return }

        // A pasted get.php link with embedded login can be loaded as an Xtream account (richer data: VOD info,
        // series, account status, catch-up) or kept as a plain M3U playlist; the user decides once.
        if (t == SourceType.M3U && !keepAsM3u && (editing?.type != SourceType.M3U || editing?.url != server)) {
            if (XtreamUrls.parseLogin(server) != null) {
                val visit = editorVisit
                Dialogs.choose(this, "This link contains an Xtream Codes login", listOf(
                    "Use as Xtream Codes (recommended: series, account status, catch-up)",
                    "Keep as M3U playlist",
                )) { i ->
                    if (!authorization.isCurrent(visit) || !authorization.isAuthorized || !flow.isCurrentPolicy(visitPolicy)) return@choose
                    if (i == 0) setType(SourceType.XTREAM) else keepAsM3u = true
                    save()
                }
                return
            }
        }
        if (t == SourceType.XTREAM) {
            XtreamUrls.parseLogin(server)?.let { login -> server = login.base; username = login.username; password = login.password }
            server = XtreamUrls.normalizeBase(server)
            if (username.isEmpty() || password.isEmpty()) { status.text = "Enter the username and password from your IPTV provider."; return }
        } else if (!server.contains("://")) {
            server = "http://$server"
        }
        val displayName = name.text.toString().trim().ifEmpty {
            runCatching { java.net.URI(server).host }.getOrNull() ?: "Playlist"
        }
        val p = Playlist(
            id = saveState.targetId, name = displayName, type = t, url = server,
            username = if (t == SourceType.XTREAM) username else "", password = if (t == SourceType.XTREAM) password else "",
            epgUrl = epg.text.toString().trim(), userAgent = ua.text.toString().trim(),
        )
        savePlaylist(p)
    }

    private fun savePlaylist(p: Playlist) {
        if (busy || isFinishing || !authorization.isAuthorized || !flow.isCurrentPolicy(visitPolicy)) return
        if (inheritedSettings && !flow.isAuthorized(this)) return
        if (!SecureTransport.isNetworkUrl(p.url)) {
            status.text = SecureTransport.NETWORK_URL_REQUIRED
            url.requestFocus()
            return
        }
        if (p.epgUrl.isNotBlank() && !SecureTransport.isNetworkUrl(p.epgUrl)) {
            status.text = "Enter a valid HTTP or HTTPS guide address, or leave it empty."
            epg.requestFocus()
            return
        }
        val base = saveState.targetId.takeIf { it != 0L }?.let { app.repo.playlist(it) }
        if (!saveState.canSaveTarget(base != null)) {
            status.text = "Playlist no longer exists. Return to Playlists and try again."
            return
        }
        val sourceChanged = base == null || base.type != p.type || base.url != p.url || base.username != p.username || base.password != p.password || base.userAgent != p.userAgent
        val refreshRequired = saveState.shouldRefresh(sourceChanged, base?.epgUrl != p.epgUrl,
            hasLoadedCatalog = base != null && app.repo.hasUsableCatalog(base.id),
            previousLoadFailed = base?.lastRefreshError?.isNotBlank() == true || base?.epgLastError?.isNotBlank() == true)
        val previousActive = app.settings.activePlaylistId
        val id = app.repo.savePlaylist(p.copy(id = saveState.targetId))
        if (id <= 0) { status.text = "Could not save the playlist."; return }
        if (!saveState.saved(id, refreshRequired)) { status.text = "Could not save the playlist. Return to Playlists and try again."; return }
        val saved = app.repo.playlist(id)
        if (saved == null) { status.text = "Playlist no longer exists. Return to Playlists and try again."; return }
        if (!refreshRequired) { app.settings.activePlaylistId = id; finish(); return }
        // Keep the current working playlist active until the saved one actually loads.
        val keepPrevious = previousActive != id && app.repo.playlist(previousActive) != null
        setEditorBusy(true)
        status.text = "Connecting to provider…"
        val visit = editorVisit
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { Refresher.refreshAll(saved) { msg -> runOnUiThread {
                    if (authorization.isCurrent(visit) && authorization.isAuthorized && flow.isCurrentPolicy(visitPolicy)) status.text = msg
                } } }
            }
            busy = false
            if (!authorization.isCurrent(visit) || !authorization.isAuthorized || !flow.isCurrentPolicy(visitPolicy) ||
                (inheritedSettings && !flow.isAuthorized(this@PlaylistEditActivity))) {
                if (authorization.isAuthorized && flow.isCurrentPolicy(visitPolicy) && (!inheritedSettings || flow.isAuthorized(this@PlaylistEditActivity))) setEditorBusy(false)
                return@launch
            }
            setEditorBusy(false)
            result.onSuccess { warning ->
                if (!saveState.refreshSucceeded(id)) return@onSuccess
                app.settings.activePlaylistId = id
                val fresh = app.repo.playlist(id)
                val summary = fresh?.let { "Loaded ${it.liveCount} channels, ${it.movieCount} movies, ${it.seriesCount} series." }.orEmpty()
                Dialogs.toast(this@PlaylistEditActivity, listOfNotNull(summary, warning).joinToString("\n"))
                finish()
            }.onFailure { e ->
                val kept = if (keepPrevious) " Your active playlist was not changed." else ""
                status.text = "Playlist not loaded. ${Nav.describeError(e)}$kept\nCorrect the connection details and choose Save and load to retry."
            }
        }
    }

    private fun setEditorBusy(value: Boolean) {
        busy = value
        btnPreset?.isEnabled = !value
        listOf<View>(name, url, user, pass, epg, ua, showPassword, btnM3u, btnXtream, btnSave)
            .forEach { it.isEnabled = !value }
    }

    companion object {
        const val EXTRA_ID = "playlist_id"
        const val SETTINGS_LOCK_MESSAGE = "When Settings lock is on, editing or deleting uses the current unlock or asks for the Settings PIN."

        fun editIntent(context: Context, id: Long): Intent =
            Intent(context, PlaylistEditActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
