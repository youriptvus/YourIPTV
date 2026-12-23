package com.youriptv.app

import com.youriptv.app.data.AdminCredential
import com.youriptv.app.data.AdminMigration
import com.youriptv.app.data.AdminState
import com.youriptv.app.data.AdminStorageException
import com.youriptv.app.data.AdminStore
import com.youriptv.app.data.PinCheck
import com.youriptv.app.data.PinKind
import com.youriptv.app.data.PinVault
import com.youriptv.app.data.SettingsLockPolicy
import com.youriptv.app.data.StringStore
import com.youriptv.app.ui.AdminEnrollment
import org.junit.Assert.*
import org.junit.Test

class AdminPersistenceTest {
    private class Preferences : StringStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(values: Map<String, String?>) {
            values.forEach { (key, value) -> if (value == null) this.values.remove(key) else this.values[key] = value }
        }
    }

    private class FaultStore(val durable: MemoryAdminStore = MemoryAdminStore()) : AdminStore {
        var readFails = false
        var initializeFails = false
        var replaceFails = false
        var replaceThrows = false
        var unreadableAfterCommit = false
        override fun read(): AdminState? {
            if (readFails) throw AdminStorageException()
            return durable.read()
        }
        override fun initialize(initial: AdminState): AdminState {
            if (initializeFails) throw AdminStorageException()
            return durable.initialize(initial)
        }
        override fun replace(credential: AdminCredential): Boolean {
            if (replaceThrows) throw AdminStorageException()
            if (replaceFails) return false
            return durable.replace(credential).also { if (unreadableAfterCommit) readFails = true }
        }
    }

    private fun unavailable(action: () -> Unit) {
        try { action(); fail("Unavailable authority must not be treated as absent") }
        catch (_: AdminStorageException) { }
    }

    @Test fun freshAndPreviouslyInitializedFreshInstallsHaveNoLegacyAuthority() {
        assertEquals(AdminState(), AdminMigration.initialState(emptyMap<String, Any>()))
        assertEquals(AdminState(), AdminMigration.initialState(mapOf(SettingsLockPolicy.PLAY_INITIALIZED_KEY to true, "resume_last" to true)))
        val fresh = PinVault(Preferences(), MemoryAdminStore())
        assertTrue(fresh.needsAdminSetup())
        assertFalse(fresh.hasAdmin())
    }

    @Test fun retiredFlagsDoNotCreateAuthorityAndEnrollmentPreservesIndependentPins() {
        val prefs = Preferences()
        prefs.values["play_legacy_admin_allowed"] = "true"
        val authority = MemoryAdminStore()
        val vault = PinVault(prefs, authority, { AdminMigration.initialState(prefs.values) })
        vault.set(PinKind.PARENTAL, "3931")
        vault.set(PinKind.SETTINGS, "7162")
        val previousPins = prefs.values.toMap()
        assertTrue(vault.needsAdminSetup())
        assertTrue(vault.setAdmin("826431"))
        assertEquals(previousPins, prefs.values)
        val reopened = PinVault(prefs, authority, { error("A committed authority must not import preferences again") })
        assertEquals(PinCheck.Ok, reopened.checkAdmin("826431"))
        assertEquals(PinCheck.Ok, reopened.checkSettingsAccess("7162"))
        assertTrue(reopened.checkAdmin("7162") is PinCheck.Wrong)
        assertEquals(PinCheck.Ok, reopened.check(PinKind.PARENTAL, "3931"))
    }

    @Test fun oldLocalAdminCredentialWinsOverLegacyFlagAndSurvivesCheckedImport() {
        val salt = "ab".repeat(16)
        val initial = AdminMigration.initialState(mapOf("admin_pin_salt" to salt,
            "admin_pin_hash" to PinVault.hash("826431", salt), "play_legacy_admin_allowed" to "true"))
        val authority = MemoryAdminStore()
        val vault = PinVault(Preferences(), authority, { initial })
        assertTrue(vault.hasAdmin())
        assertEquals(PinCheck.Ok, vault.checkAdmin("826431"))
        assertEquals(initial, authority.state)
    }

    @Test fun missingOrMalformedOldCredentialCannotBecomeFirstInstallSetup() {
        for (snapshot in listOf(mapOf("admin_pin_hash" to "incomplete"),
            mapOf("admin_pin_salt" to "invalid", "admin_pin_hash" to "invalid"))) {
            val store = MemoryAdminStore()
            val vault = PinVault(Preferences(), store, { AdminMigration.initialState(snapshot) })
            unavailable { vault.needsAdminSetup() }
            assertFalse(vault.setAdmin("826431"))
            assertNull(store.state)
        }
    }

    @Test fun readFailureDoesNotFallBackToLegacyOrAdminSetupButCustomAccessRemainsIndependent() {
        val prefs = Preferences()
        prefs.values["play_legacy_admin_allowed"] = "true"
        val store = FaultStore().apply { readFails = true }
        val vault = PinVault(prefs, store, { AdminMigration.initialState(prefs.values) })
        vault.set(PinKind.SETTINGS, "7162")
        unavailable { vault.hasAdmin() }
        unavailable { vault.needsAdminSetup() }
        unavailable { vault.checkAdmin("826431") }
        assertEquals(PinCheck.Ok, vault.checkSettingsAccess("7162"))
        assertFalse(vault.setAdmin("826431"))
        assertNull(store.durable.state)
    }

    @Test fun failedInitializationCannotAuthorizeOrAdvanceEnrollment() {
        val store = FaultStore().apply { initializeFails = true }
        val vault = PinVault(Preferences(), store)
        unavailable { vault.needsAdminSetup() }
        var saved = 0
        var failures = 0
        AdminEnrollment.finish({ vault.setAdmin("826431") }, { failures++ }, { saved++ })
        assertEquals(0, saved)
        assertEquals(1, failures)
        assertNull(store.durable.state)
    }

    @Test fun adminReadFailureStillConsumesTheSharedSettingsAttemptBudgetAcrossReconstruction() {
        val prefs = Preferences()
        val store = FaultStore().apply { readFails = true }
        var now = 1_000_000L
        val vault = PinVault(prefs, store, clock = { now })
        vault.set(PinKind.SETTINGS, "7162")
        repeat(PinVault.MAX_ATTEMPTS) { attempt ->
            unavailable { vault.checkSettingsAccess("9999") }
            assertEquals(attempt + 1, vault.failures(PinKind.SETTINGS))
        }
        val reopened = PinVault(prefs, store, clock = { now })
        assertTrue(reopened.checkSettingsAccess("7162") is PinCheck.LockedOut)
        assertTrue(reopened.checkAdmin("826431") is PinCheck.LockedOut)
        now += PinVault.lockoutMs(PinVault.MAX_ATTEMPTS)
        assertEquals(PinCheck.Ok, reopened.checkSettingsAccess("7162"))
        unavailable { reopened.checkAdmin("826431") }
        assertEquals(1, reopened.failures(PinKind.SETTINGS))
    }

    @Test fun failedAndThrowingReplacementKeepOldAuthorityAfterReconstruction() {
        for (throwing in listOf(false, true)) {
            val prefs = Preferences()
            val store = FaultStore()
            val vault = PinVault(prefs, store)
            assertTrue(vault.setAdmin("826431"))
            val previous = store.durable.state
            store.replaceFails = !throwing
            store.replaceThrows = throwing
            var saved = 0
            var failures = 0
            AdminEnrollment.finish({ vault.setAdmin("537284") }, { failures++ }, { saved++ })
            assertEquals(0, saved)
            assertEquals(1, failures)
            assertEquals(previous, store.durable.state)
            val reopened = PinVault(prefs, store.durable)
            assertEquals(PinCheck.Ok, reopened.checkAdmin("826431"))
            assertTrue(reopened.checkAdmin("537284") is PinCheck.Wrong)
        }
    }

    @Test fun committedReplacementIsNotReportedFailedByAnExtraReadback() {
        val store = FaultStore()
        val vault = PinVault(Preferences(), store)
        assertTrue(vault.setAdmin("826431"))
        store.unreadableAfterCommit = true
        var saved = 0
        var failures = 0
        AdminEnrollment.finish({ vault.setAdmin("537284") }, { failures++ }, { saved++ })
        assertEquals(1, saved)
        assertEquals(0, failures)
        val reopened = PinVault(Preferences(), store.durable)
        assertEquals(PinCheck.Ok, reopened.checkAdmin("537284"))
        assertTrue(reopened.checkAdmin("826431") is PinCheck.Wrong)
    }

    @Test fun enrollmentFailureDispatchNeverRunsProtectedSuccess() {
        var saved = 0
        var failures = 0
        AdminEnrollment.finish({ false }, { failures++ }, { saved++ })
        AdminEnrollment.finish({ throw AdminStorageException() }, { failures++ }, { saved++ })
        assertEquals(0, saved)
        assertEquals(2, failures)
    }
}
