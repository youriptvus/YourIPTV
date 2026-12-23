package com.youriptv.app

import android.content.SharedPreferences
import com.youriptv.app.data.ManagedPinAuthorization as Policy
import com.youriptv.app.data.ManagedPinRecovery
import com.youriptv.app.data.PinKind
import org.junit.Assert.*
import org.junit.Test

/** Persistence boundary fixtures; signed-policy validation has its own focused core tests. */
class ManagedPinRecoveryPersistenceTest {
    private val prefs = MemoryPreferences()
    private var configuration: ManagedPinRecovery.Configuration? = ManagedPinRecovery.Configuration("generated-key", "generated-device", "generated-policy")
    private var mode = Policy.Mode.ONE_TIME
    private var identity = "generated-device"
    private var wall = 1_800_000_000L
    private val health = ManagedPinRecovery.StorageHealth()
    private val expectedPin = "82461397"

    private fun service() = ManagedPinRecovery(prefs, { configuration }, { wall }, { current, kind, pin, now ->
        if (current.authorization != "generated-policy" || pin != expectedPin) null else Policy.Grant(
            "generated-authorization", mode, "a".repeat(64), identity, now + 900L, now, Policy.Scope.BOTH)
    }, health)

    @Test fun unenrolledAndRemovedLiveConfigurationNeverAuthorize() {
        configuration = null
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
        assertTrue(prefs.values.isEmpty())
        configuration = ManagedPinRecovery.Configuration("generated-key", "generated-device", "generated-policy")
        mode = Policy.Mode.CREDENTIAL
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        configuration = null
        assertFalse(service().verify(PinKind.PARENTAL, expectedPin))
    }

    @Test fun oneTimeAuthorizationIsConsumedAtomicallyAndCannotReplayAfterReconstruction() {
        val before = prefs.commits
        assertTrue(service().verify(PinKind.PARENTAL, expectedPin))
        assertEquals(before + 1, prefs.commits)
        assertFalse(service().verify(PinKind.PARENTAL, expectedPin))
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
    }

    @Test fun credentialIsDeviceSpecificReusableAndSettingsScopeCoversItsExistingAdminPrompt() {
        mode = Policy.Mode.CREDENTIAL
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin, adminOnly = true))
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        assertTrue(service().verify(PinKind.PARENTAL, expectedPin))
        assertFalse(service().verify(PinKind.SETTINGS, "00000000"))
        assertFalse(service().verify(PinKind.PARENTAL, expectedPin, adminOnly = true))
    }

    @Test fun recoveryPreservesAllExistingPinsProtectionAndApplicationData() {
        val existing = mapOf<String, Any>(
            "pin_hash" to "retained-parental", "settings_pin_hash" to "retained-settings",
            "settings_lock_enabled" to true, "admin_pin_hash" to "retained-admin",
            "pin_salt" to "retained-salt", "settings_pin_fails" to "3",
            "playlists" to "retained", "credentials" to "generated-fixture",
            "favorites" to setOf("one"), "history" to "retained-progress", "buffer_ms" to 3000,
        )
        prefs.values.putAll(existing)
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        existing.forEach { (key, value) -> assertEquals(key, value, prefs.values[key]) }
        assertTrue(prefs.values.keys.filter { it !in existing }.all { it.startsWith("managed_recovery_") })
    }

    @Test fun reassigningIdentityDoesNotForgetOldOneTimeConsumption() {
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        identity = "different-enrolled-device"
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        identity = "generated-device"
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
    }

    @Test fun backwardWallClockCannotReviveAnEarlierAuthorizationAfterSuccessfulUse() {
        mode = Policy.Mode.CREDENTIAL
        assertTrue(service().verify(PinKind.SETTINGS, expectedPin))
        wall -= 60L
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
    }

    @Test fun failedCommitRestoresTouchedMemoryAndNeverReportsSuccessOrPermitsRetry() {
        prefs.values["settings_pin_hash"] = "retained"
        val original = prefs.values.toMap()
        prefs.failNextCommit = true
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
        assertEquals(original, prefs.values)
        assertFalse(service().verify(PinKind.SETTINGS, expectedPin))
    }

    private class MemoryPreferences : SharedPreferences {
        val values = linkedMapOf<String, Any>()
        var commits = 0
        var failNextCommit = false
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String?) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = linkedMapOf<String, Any?>()
            private var clear = false
            override fun putString(key: String?, value: String?) = apply { changes[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { changes[key!!] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { changes[key!!] = value }
            override fun putLong(key: String?, value: Long) = apply { changes[key!!] = value }
            override fun putFloat(key: String?, value: Float) = apply { changes[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { changes[key!!] = value }
            override fun remove(key: String?) = apply { changes[key!!] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                commits++
                if (clear) values.clear()
                changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                return if (failNextCommit) { failNextCommit = false; false } else true
            }
            override fun apply() { commit() }
        }
    }
}
