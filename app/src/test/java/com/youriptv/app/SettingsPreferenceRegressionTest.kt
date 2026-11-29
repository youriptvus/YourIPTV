package com.youriptv.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.youriptv.app.data.Settings
import com.youriptv.app.data.SettingsLockPolicy
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Executes the real settings initialization/getters against durable in-memory preferences. */
class SettingsPreferenceRegressionTest {
    private class Preferences(initial: Map<String, Any> = emptyMap()) {
        private val values = initial.toMutableMap()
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
                "toString" -> "In-memory test preferences"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args[0]
                else -> error("Unsupported preferences operation: ${method.name}")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val pending = mutableMapOf<String, Any?>()
            var clear = false
            return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, arguments ->
                val args = arguments.orEmpty()
                when (method.name) {
                    "putBoolean", "putInt", "putLong", "putFloat", "putString", "putStringSet" -> {
                        pending[args[0] as String] = args[1]; proxy
                    }
                    "remove" -> { pending[args[0] as String] = null; proxy }
                    "clear" -> { clear = true; proxy }
                    "commit", "apply" -> {
                        if (clear) values.clear()
                        pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        if (method.name == "commit") true else null
                    }
                    "toString" -> "In-memory test editor"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args[0]
                    else -> error("Unsupported editor operation: ${method.name}")
                }
            } as SharedPreferences.Editor
        }

        fun context() = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
    }

    @Test fun freshAutoplayIsEnabledAndAnExplicitOffSurvivesSettingsRecreation() {
        val preferences = Preferences()
        val settings = Settings(preferences.context())
        assertTrue(settings.autoPlayNextEpisode)
        settings.autoPlayNextEpisode = false
        assertFalse(Settings(preferences.context()).autoPlayNextEpisode)
        settings.autoPlayNextEpisode = true
        assertTrue(Settings(preferences.context()).autoPlayNextEpisode)
    }

    @Test fun previouslySavedAutoplayOffIsNeverReplacedByTheNewDefault() {
        val preferences = Preferences(mapOf("auto_next_episode" to false))
        repeat(3) { assertFalse(Settings(preferences.context()).autoPlayNextEpisode) }
    }

    @Test fun freshSettingsLockDefaultsOffAndPersistsAcrossRecreation() {
        val preferences = Preferences()
        assertFalse(Settings(preferences.context()).isSettingsLocked())
        assertTrue(preferences.preferences.contains(SettingsLockPolicy.LOCAL_KEY))
        assertFalse(Settings(preferences.context()).isSettingsLocked())
    }

    @Test fun explicitSettingsLockChoiceWinsOverTheLegacyRestrictionOnEveryOpening() {
        for (choice in listOf(false, true)) {
            val preferences = Preferences(mapOf(SettingsLockPolicy.LOCAL_KEY to choice, "lock_settings" to true))
            repeat(3) { assertEquals(choice, Settings(preferences.context()).isSettingsLocked()) }
        }
    }
}
