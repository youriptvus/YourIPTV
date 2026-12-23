package com.youriptv.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import com.youriptv.app.data.PinCheck
import com.youriptv.app.data.PinKind
import com.youriptv.app.data.Settings
import com.youriptv.app.data.SettingsLockPolicy
import com.youriptv.app.data.ItemKind
import com.youriptv.app.data.MediaItem
import org.json.JSONArray
import org.json.JSONObject

/** Only generated preferences are used. Never reads, clears or changes the user's settings. */
class SettingsDefaultsInstrumentation : Instrumentation() {
    private var liveRecallOnly = false
    override fun onCreate(arguments: Bundle?) {
        liveRecallOnly = arguments?.getString("liveRecallOnly") == "true"
        super.onCreate(arguments)
        start()
    }
    override fun onStart() {
        if (targetContext.packageName != "com.youriptv.app.playtest") {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("error", "Isolated package required") }); return
        }
        waitForIdleSync()
        val results = JSONArray()
        val names = mutableListOf<String>()
        val prefix = "settings_defaults_qa_${System.nanoTime()}_"
        var failures = 0
        fun fixture(label: String): Context {
            val name = prefix + label
            names.add(name)
            return object : ContextWrapper(targetContext) {
                override fun getApplicationContext(): Context = this
                override fun getDatabasePath(ignored: String): java.io.File = targetContext.getDatabasePath(name + "_local-admin.db")
                override fun getSharedPreferences(ignored: String, mode: Int): SharedPreferences =
                    targetContext.getSharedPreferences(name, mode)
            }
        }
        fun checkStep(name: String, recall: Boolean = false, action: () -> Unit) {
            if (liveRecallOnly && !recall) return
            try { action(); results.put(JSONObject().put("name", name).put("passed", true)) }
            catch (error: Throwable) { failures++; results.put(JSONObject().put("name", name)
                .put("passed", false).put("type", error.javaClass.simpleName).put("message", error.message.orEmpty().take(400))
                .put("stack", error.stackTrace.take(8).joinToString("\n"))) }
        }
        fun removeChoice(context: Context, removePlayInitialization: Boolean = true) {
            val edit = context.getSharedPreferences("settings", 0).edit().remove(SettingsLockPolicy.LOCAL_KEY)
            if (removePlayInitialization) edit.remove(SettingsLockPolicy.PLAY_INITIALIZED_KEY)
            check(edit.commit())
        }
        try {
            checkStep("remembered Live URL and playlist provenance persist as one tuple") {
                val c = fixture("live_tuple")
                val item = MediaItem(playlistId = 37, kind = ItemKind.LIVE, name = "Synthetic live", group = "QA",
                    url = "https://startup-fixture.invalid/channel")
                Settings(c).rememberLiveChannel(item)
                val saved = Settings(c)
                check(saved.lastChannelUrl == item.url && saved.lastLivePlaylistId == item.playlistId)
                saved.rememberLiveChannel(item.copy(kind = ItemKind.MOVIE))
                saved.rememberLiveChannel(item.copy(isCatchup = true))
                saved.rememberLiveChannel(item.copy(isLocal = true))
                check(saved.lastChannelUrl == item.url && saved.lastLivePlaylistId == item.playlistId)
                saved.lastChannelUrl = "https://startup-fixture.invalid/legacy-import"
                check(Settings(c).lastLivePlaylistId == 0L)
            }
            checkStep("previous live channel survives reconstruction, finite playback and duplicate callbacks", recall = true) {
                val c = fixture("live_recall_persist")
                val a = MediaItem(playlistId = 37, kind = ItemKind.LIVE, name = "Channel A", group = "QA",
                    url = "https://recall-fixture.invalid/channel-a")
                val b = a.copy(name = "Channel B", url = "https://recall-fixture.invalid/channel-b")
                Settings(c).rememberLiveChannel(a, "fixture-account")
                Settings(c).rememberLiveChannel(b, "fixture-account")
                val reopened = Settings(c)
                reopened.rememberLiveChannel(b.copy(kind = ItemKind.MOVIE), "fixture-account")
                reopened.rememberLiveChannel(b.copy(kind = ItemKind.EPISODE), "fixture-account")
                reopened.rememberLiveChannel(b.copy(isCatchup = true), "fixture-account")
                reopened.rememberLiveChannel(b.copy(isLocal = true), "fixture-account")
                reopened.rememberLiveChannel(b, "fixture-account")
                check(Settings(c).previousLiveChannel(b)?.url == a.url)
                check(Settings(c).lastChannelUrl == b.url && Settings(c).lastLivePlaylistId == b.playlistId)
                reopened.rememberLiveChannel(a, "fixture-account")
                check(Settings(c).previousLiveChannel(a)?.url == b.url)
            }
            checkStep("portable restore excludes local recall without changing Settings PIN protection", recall = true) {
                val c = fixture("live_recall_restore")
                val s = Settings(c)
                val a = MediaItem(playlistId = 37, kind = ItemKind.LIVE, name = "Channel A", group = "QA",
                    url = "https://recall-fixture.invalid/channel-a")
                val b = a.copy(url = "https://recall-fixture.invalid/channel-b")
                s.pins.set(PinKind.SETTINGS, "6042")
                val locked = s.settingsLockEnabled
                s.rememberLiveChannel(a, "fixture-account"); s.rememberLiveChannel(b, "fixture-account")
                check(s.backupValues().keys.none { it.startsWith("live_recall_") || it == "last_live_playlist" })
                s.restoreValues(s.backupValues() + mapOf("live_recall_previous_url" to a.url))
                val reopened = Settings(c)
                check(reopened.previousLiveChannel(b) == null && reopened.lastLivePlaylistId == 0L)
                check(c.getSharedPreferences("settings", 0).all.keys.none { it.startsWith("live_recall_") })
                check(reopened.settingsLockEnabled == locked && reopened.pins.checkSettingsAccess("6042") == PinCheck.Ok)
            }
            checkStep("playlist deletion drops owned recall while preserving an equal URL in another playlist", recall = true) {
                val c = fixture("live_recall_delete")
                val s = Settings(c)
                val a = MediaItem(playlistId = 37, kind = ItemKind.LIVE, name = "Channel A", group = "QA",
                    url = "https://recall-fixture.invalid/shared-channel")
                val other = a.copy(playlistId = 38)
                s.rememberLiveChannel(a, "fixture-account-a"); s.rememberLiveChannel(other, "fixture-account-b")
                s.forgetPlaylist(a.playlistId, ownsLastChannel = true)
                check(Settings(c).lastLivePlaylistId == other.playlistId && s.lastChannelUrl == other.url)
                check(Settings(c).previousLiveChannel(other) == null)
                s.forgetPlaylist(other.playlistId, ownsLastChannel = false)
                check(Settings(c).lastChannelUrl.isEmpty() && Settings(c).lastLivePlaylistId == 0L)
                check(c.getSharedPreferences("settings", 0).all.keys.none { it.startsWith("live_recall_") })
            }
            checkStep("legacy URL assignment and changed source identity cannot resurrect old live recall", recall = true) {
                val c = fixture("live_recall_legacy")
                val s = Settings(c)
                val a = MediaItem(playlistId = 37, kind = ItemKind.LIVE, name = "Channel A", group = "QA",
                    url = "https://recall-fixture.invalid/channel-a")
                val b = a.copy(url = "https://recall-fixture.invalid/channel-b")
                s.rememberLiveChannel(a, "fixture-account"); s.rememberLiveChannel(b, "fixture-account")
                s.lastChannelUrl = a.url
                check(Settings(c).lastLivePlaylistId == 0L && Settings(c).previousLiveChannel(b) == null)
                check(c.getSharedPreferences("settings", 0).all.keys.none { it.startsWith("live_recall_") })
                s.rememberLiveChannel(a, "fixture-account"); s.rememberLiveChannel(b, "fixture-account")
                s.rememberLiveChannel(b, "replacement-account")
                check(Settings(c).previousLiveChannel(b) == null)
                check(c.getSharedPreferences("settings", 0).all.values.none { it == a.url })
            }
            checkStep("fresh autoplay defaults ON without writing a user choice") {
                val c = fixture("autoplay_fresh")
                check(Settings(c).autoPlayNextEpisode)
                check(!c.getSharedPreferences("settings", 0).contains("auto_next_episode"))
                check(Settings(c).autoPlayNextEpisode)
            }
            checkStep("existing preferences without an autoplay choice default ON") {
                val c = fixture("autoplay_existing")
                check(c.getSharedPreferences("settings", 0).edit().putBoolean("resume_last", false).commit())
                check(Settings(c).autoPlayNextEpisode)
            }
            checkStep("explicit autoplay OFF survives Settings reconstruction") {
                val c = fixture("autoplay_off")
                Settings(c).autoPlayNextEpisode = false
                check(!Settings(c).autoPlayNextEpisode)
                check(c.getSharedPreferences("settings", 0).contains("auto_next_episode"))
                check(!Settings(c).autoPlayNextEpisode)
            }
            checkStep("autoplay ON survives reconstruction independently of Settings lock") {
                val c = fixture("autoplay_on")
                Settings(c).autoPlayNextEpisode = true
                check(Settings(c).autoPlayNextEpisode)
                check(!Settings(c).settingsLockEnabled)
            }
            checkStep("fresh default is OFF and remains OFF after Settings reconstruction") {
                val c = fixture("fresh")
                check(!Settings(c).settingsLockEnabled)
                check(c.getSharedPreferences("settings", 0).contains(SettingsLockPolicy.LOCAL_KEY))
                check(!Settings(c).settingsLockEnabled)
            }
            checkStep("unrelated existing preferences do not enable the Settings lock") {
                val c = fixture("existing")
                c.getSharedPreferences("settings", 0).edit().putBoolean("resume_last", true).commit()
                check(!Settings(c).settingsLockEnabled)
            }
            checkStep("previous explicit ON survives initialization") {
                val c = fixture("on")
                c.getSharedPreferences("settings", 0).edit().putBoolean(SettingsLockPolicy.LOCAL_KEY, true).commit()
                check(Settings(c).settingsLockEnabled)
            }
            checkStep("previous explicit OFF wins even when a Settings PIN exists") {
                val c = fixture("off")
                val s = Settings(c); s.pins.set(PinKind.SETTINGS, "6042")
                check(!Settings(c).settingsLockEnabled)
                check(Settings(c).pins.checkSettingsAccess("6042") == PinCheck.Ok)
            }
            checkStep("existing Settings PIN keeps a missing-choice upgrade protected") {
                val c = fixture("pin")
                Settings(c).pins.set(PinKind.SETTINGS, "6042"); removeChoice(c)
                val s = Settings(c)
                check(s.settingsLockEnabled)
                check(s.pins.checkSettingsAccess("6042") == PinCheck.Ok)
            }
            checkStep("legacy Settings restriction and its parental PIN are preserved") {
                val c = fixture("legacy")
                Settings(c).pins.set(PinKind.PARENTAL, "3951"); removeChoice(c)
                c.getSharedPreferences("settings", 0).edit().putBoolean("lock_settings", true).commit()
                val s = Settings(c)
                check(s.settingsLockEnabled)
                check(s.pins.check(PinKind.PARENTAL, "3951") == PinCheck.Ok)
            }
            checkStep("parental PIN alone stays independent of the Settings default") {
                val c = fixture("parental")
                Settings(c).pins.set(PinKind.PARENTAL, "3951"); removeChoice(c)
                val s = Settings(c)
                check(!s.settingsLockEnabled)
                check(s.pins.check(PinKind.PARENTAL, "3951") == PinCheck.Ok)
            }
            checkStep("Admin PIN remains protected while ordinary Settings default OFF") {
                val c = fixture("admin")
                Settings(c).pins.setAdmin("738164"); removeChoice(c)
                val s = Settings(c)
                check(!s.settingsLockEnabled)
                check(s.pins.checkAdmin("738164") == PinCheck.Ok)
            }
            checkStep("existing Settings PIN protects missing local state after Play initialization") {
                val c = fixture("restored")
                Settings(c).pins.set(PinKind.SETTINGS, "6042"); removeChoice(c, false)
                check(Settings(c).settingsLockEnabled)
            }
        } finally {
            names.forEach { name ->
                check(name.startsWith(prefix))
                targetContext.deleteSharedPreferences(name)
                targetContext.deleteDatabase(name + "_local-admin.db")
            }
        }
        finish(if (failures == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("results", results.toString()); putInt("failures", failures)
        })
    }
}
