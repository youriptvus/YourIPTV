package com.youriptv.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import com.youriptv.app.data.AdminStorageException
import com.youriptv.app.data.PinCheck
import com.youriptv.app.data.PinKind
import com.youriptv.app.data.PinVault
import com.youriptv.app.data.SQLiteAdminStore
import com.youriptv.app.data.Settings
import com.youriptv.app.data.SettingsLockPolicy
import com.youriptv.app.ui.AdminEnrollment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Transaction rollback/reopen checks use only uniquely named generated data in an isolated app. */
class AdminPersistenceInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        if (!targetContext.packageName.endsWith(".playtest") ||
            targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("error", "Isolated debug app required") })
            return
        }
        waitForIdleSync()
        val results = JSONArray()
        val stores = mutableListOf<SQLiteAdminStore>()
        val names = mutableListOf<String>()
        val prefix = "admin_persistence_qa_${System.nanoTime()}_"
        var failures = 0
        fun fixture(label: String): Context {
            val name = prefix + label
            names += name
            return object : ContextWrapper(targetContext) {
                override fun getApplicationContext(): Context = this
                override fun getSharedPreferences(ignored: String, mode: Int): SharedPreferences =
                    targetContext.getSharedPreferences(name, mode)
                override fun getDatabasePath(ignored: String): File = targetContext.getDatabasePath(name + ".db")
            }
        }
        fun store(context: Context) = SQLiteAdminStore(context).also { stores += it }
        fun step(name: String, action: () -> Unit) {
            try { action(); results.put(JSONObject().put("name", name).put("passed", true)) }
            catch (error: Throwable) {
                failures++
                results.put(JSONObject().put("name", name).put("passed", false).put("type", error.javaClass.simpleName))
            }
        }
        fun unavailable(action: () -> Unit) {
            try { action(); error("Unavailable authority was accepted") } catch (_: AdminStorageException) { }
        }
        fun trigger(context: Context, sql: String) {
            SQLiteDatabase.openDatabase(context.getDatabasePath("local-admin.db").absolutePath, null,
                SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql) }
        }
        try {
            step("fresh ordinary Settings remains off and local Admin is not a shared default") {
                val c = fixture("fresh")
                val first = Settings(c, store(c))
                check(!first.settingsLockEnabled && first.pins.needsAdminSetup())
                check(Settings(c, store(c)).pins.needsAdminSetup())
            }
            step("committed local Admin survives database close and reconstruction without changing independent PINs") {
                val c = fixture("committed")
                val authority = store(c)
                val first = Settings(c, authority)
                first.pins.set(PinKind.PARENTAL, "3931")
                first.pins.set(PinKind.SETTINGS, "7162")
                check(first.pins.setAdmin("826431"))
                authority.close()
                val reopened = Settings(c, store(c))
                check(!reopened.settingsLockEnabled)
                check(reopened.pins.checkAdmin("826431") == PinCheck.Ok)
                check(reopened.pins.checkSettingsAccess("7162") == PinCheck.Ok)
                check(reopened.pins.checkAdmin("7162") is PinCheck.Wrong)
                check(reopened.pins.check(PinKind.PARENTAL, "3931") == PinCheck.Ok)
            }
            step("existing local Admin preferences are imported without replacing the PIN") {
                val c = fixture("old_local")
                val salt = "ab".repeat(16)
                check(c.getSharedPreferences("settings", 0).edit().putString("admin_pin_salt", salt)
                    .putString("admin_pin_hash", PinVault.hash("826431", salt))
                    .putString("play_legacy_admin_allowed", "true").commit())
                val authority = store(c)
                val first = Settings(c, authority)
                check(first.pins.hasAdmin())
                authority.close()
                check(Settings(c, store(c)).pins.checkAdmin("826431") == PinCheck.Ok)
            }
            step("old installation preferences cannot grant Admin authority and deliberate enrollment persists") {
                val c = fixture("upgrade")
                check(c.getSharedPreferences("settings", 0).edit().putBoolean("resume_last", true).commit())
                val authority = store(c)
                val first = Settings(c, authority)
                check(first.pins.needsAdminSetup() && !first.settingsLockEnabled)
                check(first.pins.setAdmin("826431"))
                authority.close()
                val reopened = Settings(c, store(c))
                check(reopened.pins.checkAdmin("826431") == PinCheck.Ok)
            }
            step("aborted initialization is unavailable and cannot continue a protected action") {
                val c = fixture("abort_initialization")
                val authority = store(c)
                check(authority.read() == null)
                trigger(c, "CREATE TRIGGER reject_admin_insert BEFORE INSERT ON admin_authority BEGIN SELECT RAISE(ABORT, 'generated fixture'); END")
                val first = Settings(c, authority)
                unavailable { first.pins.needsAdminSetup() }
                var saved = false
                var failed = false
                AdminEnrollment.finish({ first.pins.setAdmin("826431") }, { failed = true }, { saved = true })
                check(failed && !saved)
                authority.close()
                val reopened = store(c)
                check(reopened.read() == null)
                unavailable { Settings(c, reopened).pins.needsAdminSetup() }
            }
            step("aborted replacement rolls back and old authority survives database reconstruction") {
                val c = fixture("abort_replacement")
                val authority = store(c)
                val first = Settings(c, authority)
                check(first.pins.setAdmin("826431"))
                trigger(c, "CREATE TRIGGER reject_admin_update BEFORE UPDATE ON admin_authority BEGIN SELECT RAISE(ABORT, 'generated fixture'); END")
                var saved = false
                var failed = false
                AdminEnrollment.finish({ first.pins.setAdmin("537284") }, { failed = true }, { saved = true })
                check(failed && !saved)
                authority.close()
                val reopened = Settings(c, store(c))
                check(reopened.pins.checkAdmin("826431") == PinCheck.Ok)
                check(reopened.pins.checkAdmin("537284") is PinCheck.Wrong)
            }
            step("missing authority table never falls back to fresh setup") {
                val c = fixture("read_error")
                val authority = store(c)
                val first = Settings(c, authority)
                check(first.pins.needsAdminSetup())
                trigger(c, "DROP TABLE admin_authority")
                unavailable { first.pins.needsAdminSetup() }
                check(!first.pins.setAdmin("826431"))
            }
            step("unavailable Admin path leaves ordinary Settings usable and fails protected operations closed") {
                val base = fixture("unavailable_path")
                val c = object : ContextWrapper(base) {
                    override fun getApplicationContext(): Context = this
                    override fun getDatabasePath(ignored: String): File = throw IllegalStateException("Generated unavailable path")
                }
                val first = Settings(c, store(c))
                check(!first.settingsLockEnabled)
                first.pins.set(PinKind.SETTINGS, "7162")
                check(first.pins.checkSettingsAccess("7162") == PinCheck.Ok)
                unavailable { first.pins.needsAdminSetup() }
                repeat(PinVault.MAX_ATTEMPTS) { unavailable { first.pins.checkSettingsAccess("9999") } }
                check(first.pins.checkSettingsAccess("7162") is PinCheck.LockedOut)
                check(!first.pins.setAdmin("826431"))
            }
            step("incomplete old Admin preferences do not crash ordinary startup or permit new authority") {
                val c = fixture("incomplete_old_admin")
                check(c.getSharedPreferences("settings", 0).edit().putString("admin_pin_hash", "generated incomplete record").commit())
                val first = Settings(c, store(c))
                check(!first.settingsLockEnabled)
                unavailable { first.pins.needsAdminSetup() }
                check(!first.pins.setAdmin("826431"))
            }
            step("delivery update preserves unlocked Settings and old flags never create Admin authority") {
                for (explicitDenial in listOf(false, true)) {
                    val c = fixture("customer_to_play_$explicitDenial")
                    val editor = c.getSharedPreferences("settings", 0).edit()
                        .putBoolean(SettingsLockPolicy.ADMIN_INITIALIZED_KEY, true)
                        .putBoolean(SettingsLockPolicy.LOCAL_KEY, false)
                    if (explicitDenial) editor.putString("play_legacy_admin_allowed", "false")
                    check(editor.commit())
                    val authority = store(c)
                    repeat(3) {
                        check(!Settings(c, authority).settingsLockEnabled)
                        check(!c.getDatabasePath("local-admin.db").exists())
                        check(c.getSharedPreferences("settings", 0).getString("play_legacy_admin_allowed", null) == if (explicitDenial) "false" else null)
                    }
                    val reopened = Settings(c, authority)
                    check(reopened.pins.needsAdminSetup())
                }
            }
            step("historic database flags cannot authorize Admin or prevent deliberate local enrollment") {
                val c = fixture("retired_database_flag")
                val authority = store(c)
                check(authority.read() == null)
                trigger(c, "INSERT INTO admin_authority(id,salt,hash,legacy_allowed) VALUES(1,NULL,NULL,1)")
                val first = Settings(c, authority)
                check(first.pins.needsAdminSetup() && !first.pins.hasAdmin())
                check(first.pins.setAdmin("826431"))
                authority.close()
                check(Settings(c, store(c)).pins.checkAdmin("826431") == PinCheck.Ok)
            }
            step("unconfigured recovery input cannot authorize local PIN checks") {
                val c = fixture("recovery_policy")
                val authority = store(c)
                val settings = Settings(c, authority)
                val vault = settings.pins
                vault.set(PinKind.PARENTAL, "3931")
                vault.set(PinKind.SETTINGS, "7162")
                check(vault.setAdmin("826431"))
                val saved = c.getSharedPreferences("settings", 0).all.filterKeys { it.endsWith("_hash") || it.endsWith("_salt") }
                val savedAdmin = authority.read()
                val unrelated = "not-a-local-credential"
                check(vault.check(PinKind.PARENTAL, unrelated) is PinCheck.Wrong)
                check(vault.check(PinKind.SETTINGS, unrelated) is PinCheck.Wrong)
                check(vault.checkSettingsAccess(unrelated) is PinCheck.Wrong)
                check(vault.checkAdmin(unrelated) is PinCheck.Wrong)
                check(c.getSharedPreferences("settings", 0).all.filterKeys { it.endsWith("_hash") || it.endsWith("_salt") } == saved && authority.read() == savedAdmin)
                check(!settings.settingsLockEnabled)
                repeat(PinVault.MAX_ATTEMPTS) { vault.checkAdmin("9999") }
                check(vault.checkSettingsAccess(unrelated) is PinCheck.LockedOut)
                check(Settings(c, store(c)).pins.checkAdmin("826431") is PinCheck.LockedOut)
            }
        } finally {
            stores.forEach { runCatching { it.close() } }
            names.forEach { name ->
                check(name.startsWith(prefix))
                targetContext.deleteSharedPreferences(name)
                targetContext.deleteDatabase(name + ".db")
            }
        }
        finish(if (failures == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("results", results.toString()); putInt("failures", failures)
        })
    }
}
