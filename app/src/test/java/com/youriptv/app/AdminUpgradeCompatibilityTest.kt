package com.youriptv.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.youriptv.app.data.AdminStorageException
import com.youriptv.app.data.PinVault
import com.youriptv.app.data.Settings
import com.youriptv.app.data.SettingsLockPolicy
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Execute real Settings startup repeatedly before the installation first opens Admin storage. */
class AdminUpgradeCompatibilityTest {
    private class Preferences(initial: Map<String, Any> = emptyMap()) {
        val values = initial.toMutableMap()
        val preferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { proxy, method, arguments ->
            val args = arguments.orEmpty()
            when (method.name) {
                "getAll" -> values.toMap()
                "contains" -> values.containsKey(args[0] as String)
                "getBoolean", "getInt", "getLong", "getFloat", "getString", "getStringSet" ->
                    values[args[0] as String] ?: args[1]
                "edit" -> editor()
                "registerOnSharedPreferenceChangeListener", "unregisterOnSharedPreferenceChangeListener" -> null
                "toString" -> "Generated upgrade preferences"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args[0]
                else -> error("Unexpected preferences operation")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val pending = mutableMapOf<String, Any?>()
            return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, arguments ->
                val args = arguments.orEmpty()
                when (method.name) {
                    "putBoolean", "putInt", "putLong", "putFloat", "putString", "putStringSet" -> {
                        pending[args[0] as String] = args[1]; proxy
                    }
                    "remove" -> { pending[args[0] as String] = null; proxy }
                    "commit", "apply" -> {
                        pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        if (method.name == "commit") true else null
                    }
                    "toString" -> "Generated upgrade editor"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args[0]
                    else -> error("Unexpected editor operation")
                }
            } as SharedPreferences.Editor
        }

        fun context() = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
    }

    @Test fun savedLockChoicesSurviveRepeatedStartupBeforeFirstAdminUse() {
        for (choice in listOf(false, true)) {
            val preferences = Preferences(mapOf(SettingsLockPolicy.ADMIN_INITIALIZED_KEY to true,
                SettingsLockPolicy.LOCAL_KEY to choice, "play_legacy_admin_allowed" to "true"))
            val authority = MemoryAdminStore()
            repeat(3) {
                assertEquals(choice, Settings(preferences.context(), authority).settingsLockEnabled)
                assertNull(authority.state)
            }
            assertTrue(Settings(preferences.context(), authority).pins.needsAdminSetup())
        }
    }

    @Test fun oldNonemptyPreferencesDoNotForceSettingsLockedOrCreateAdminAuthority() {
        val preferences = Preferences(mapOf("resume_last" to true))
        val authority = MemoryAdminStore()
        repeat(3) { assertFalse(Settings(preferences.context(), authority).settingsLockEnabled) }
        assertTrue(Settings(preferences.context(), authority).pins.needsAdminSetup())
        assertFalse(preferences.values.containsKey("play_legacy_admin_allowed"))
    }

    @Test fun historicFlagsNeverAuthorizeAdminOnEitherDeliveryUpdate() {
        for (flag in listOf("true", "false", "invalid")) {
            val preferences = Preferences(mapOf(SettingsLockPolicy.ADMIN_INITIALIZED_KEY to true,
                SettingsLockPolicy.PLAY_INITIALIZED_KEY to true, "play_legacy_admin_allowed" to flag))
            val authority = MemoryAdminStore()
            repeat(3) { assertFalse(Settings(preferences.context(), authority).settingsLockEnabled) }
            val reopened = Settings(preferences.context(), authority)
            assertTrue(reopened.pins.needsAdminSetup())
            assertFalse(reopened.pins.hasAdmin())
            assertEquals(flag, preferences.values["play_legacy_admin_allowed"])
        }
    }

    @Test fun oldLocalAdminAndExplicitUnlockedChoiceArePreserved() {
        val salt = "ab".repeat(16)
        val preferences = Preferences(mapOf("admin_pin_salt" to salt,
            "admin_pin_hash" to PinVault.hash("826431", salt), SettingsLockPolicy.LOCAL_KEY to false))
        val authority = MemoryAdminStore()
        val first = Settings(preferences.context(), authority)
        assertFalse(first.settingsLockEnabled)
        assertEquals(com.youriptv.app.data.PinCheck.Ok, first.pins.checkAdmin("826431"))
        val reopened = Settings(preferences.context(), authority)
        assertFalse(reopened.settingsLockEnabled)
        assertFalse(reopened.pins.needsAdminSetup())
        assertEquals(com.youriptv.app.data.PinCheck.Ok, reopened.pins.checkAdmin("826431"))
    }

    @Test fun customSettingsProtectionIsRetainedAndSelectedBeforeEnrollment() {
        val salt = "ab".repeat(16)
        val preferences = Preferences(mapOf("settings_pin_salt" to salt,
            "settings_pin_hash" to PinVault.hash("7162", salt)))
        val settings = Settings(preferences.context(), MemoryAdminStore())
        assertTrue(settings.settingsLockEnabled)
        assertTrue(settings.pins.needsAdminSetup())
        assertEquals(com.youriptv.app.data.PinKind.SETTINGS, settings.pins.adminEnrollmentProtection(settings.isLegacySettingsLock()))
        assertEquals(com.youriptv.app.data.PinCheck.Ok, settings.pins.check(com.youriptv.app.data.PinKind.SETTINGS, "7162"))
        assertFalse(settings.pins.hasAdmin())
    }

    @Test fun parentalBackedSettingsProtectionIsRetainedAndSelectedBeforeEnrollment() {
        val salt = "ab".repeat(16)
        val preferences = Preferences(mapOf("pin_salt" to salt, "pin_hash" to PinVault.hash("3931", salt),
            "lock_settings" to true))
        val settings = Settings(preferences.context(), MemoryAdminStore())
        assertTrue(settings.settingsLockEnabled)
        assertEquals(com.youriptv.app.data.PinKind.PARENTAL, settings.pins.adminEnrollmentProtection(settings.isLegacySettingsLock()))
        assertEquals(com.youriptv.app.data.PinCheck.Ok, settings.pins.check(com.youriptv.app.data.PinKind.PARENTAL, "3931"))
        assertTrue(settings.pins.needsAdminSetup())
    }

    @Test fun incompleteLocalAdminPreferencesRemainUnavailableWithoutLockingOrdinarySettings() {
        val preferences = Preferences(mapOf("admin_pin_hash" to "incomplete"))
        val authority = MemoryAdminStore()
        val settings = Settings(preferences.context(), authority)
        assertFalse(settings.settingsLockEnabled)
        try { settings.pins.needsAdminSetup(); fail("Incomplete local authority must be unavailable") }
        catch (_: AdminStorageException) { }
        assertNull(authority.state)
    }
}