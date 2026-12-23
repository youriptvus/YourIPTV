package com.youriptv.app

import com.youriptv.app.data.*
import org.junit.Assert.*
import org.junit.Test

/** Ordinary local PIN fields never accept a shared or synthetic recovery credential. */
class LocalPinAuthorizationTest {
    private class Preferences : StringStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(values: Map<String, String?>) {
            values.forEach { (key, value) -> if (value == null) this.values.remove(key) else this.values[key] = value }
        }
    }

    @Test fun unrelatedInputCannotAuthorizeAnyConfiguredProtection() {
        val vault = PinVault(Preferences(), MemoryAdminStore())
        vault.set(PinKind.PARENTAL, "3931")
        vault.set(PinKind.SETTINGS, "7162")
        assertTrue(vault.setAdmin("826431"))
        assertTrue(vault.check(PinKind.PARENTAL, "not-a-local-credential") is PinCheck.Wrong)
        assertTrue(vault.check(PinKind.SETTINGS, "not-a-local-credential") is PinCheck.Wrong)
        assertTrue(vault.checkSettingsAccess("not-a-local-credential") is PinCheck.Wrong)
        assertTrue(vault.checkAdmin("not-a-local-credential") is PinCheck.Wrong)
        assertEquals(PinCheck.Ok, vault.check(PinKind.PARENTAL, "3931"))
        assertEquals(PinCheck.Ok, vault.checkSettingsAccess("7162"))
        assertEquals(PinCheck.Ok, vault.checkAdmin("826431"))
    }

    @Test fun absentAdminDoesNotGrantOwnerAuthority() {
        val vault = PinVault(Preferences(), MemoryAdminStore())
        assertTrue(vault.needsAdminSetup())
        assertTrue(vault.checkAdmin("not-a-local-credential") is PinCheck.Wrong)
        assertTrue(vault.needsAdminSetup())
    }

    @Test fun failedInputsPreserveCredentialsAndPersistLockout() {
        val preferences = Preferences()
        val admin = MemoryAdminStore()
        val vault = PinVault(preferences, admin)
        vault.set(PinKind.PARENTAL, "3931")
        vault.set(PinKind.SETTINGS, "7162")
        assertTrue(vault.setAdmin("826431"))
        val hashes = preferences.values.filterKeys { it.endsWith("_hash") || it.endsWith("_salt") }
        val authority = admin.state
        repeat(PinVault.MAX_ATTEMPTS) { vault.checkAdmin("not-a-local-credential") }
        val reopened = PinVault(preferences, admin)
        assertTrue(reopened.checkSettingsAccess("7162") is PinCheck.LockedOut)
        assertEquals(hashes, preferences.values.filterKeys { it.endsWith("_hash") || it.endsWith("_salt") })
        assertEquals(authority, admin.state)
    }

    @Test fun managedCredentialIsNeverConsultedWhenNoRelevantPinExists() {
        var calls = 0
        val vault = PinVault(Preferences(), MemoryAdminStore(), managedRecoveryVerifier = { _, _, _ -> calls++; true })
        assertEquals(PinCheck.Ok, vault.check(PinKind.PARENTAL, "managed-test-input"))
        assertEquals(PinCheck.Ok, vault.check(PinKind.SETTINGS, "managed-test-input"))
        assertTrue(vault.checkSettingsAccess("managed-test-input") is PinCheck.Wrong)
        assertTrue(vault.checkAdmin("managed-test-input") is PinCheck.Wrong)
        assertEquals(0, calls)
        assertTrue(vault.needsAdminSetup())
    }

    @Test fun managedAuthenticationUsesExistingFieldsAndPreservesSavedCredentials() {
        val preferences = Preferences()
        val admin = MemoryAdminStore()
        val observed = mutableListOf<Pair<PinKind, Boolean>>()
        val vault = PinVault(preferences, admin, managedRecoveryVerifier = { kind, input, adminOnly ->
            observed += kind to adminOnly
            input == "managed-test-input"
        })
        vault.set(PinKind.PARENTAL, "3931")
        vault.set(PinKind.SETTINGS, "7162")
        assertTrue(vault.setAdmin("826431"))
        val hashes = preferences.values.toMap()
        val authority = admin.state
        assertEquals(PinCheck.Ok, vault.check(PinKind.PARENTAL, "managed-test-input"))
        assertEquals(PinCheck.Ok, vault.checkSettingsAccess("managed-test-input"))
        assertEquals(PinCheck.Ok, vault.checkAdmin("managed-test-input"))
        assertEquals(listOf(PinKind.PARENTAL to false, PinKind.SETTINGS to false, PinKind.SETTINGS to true), observed)
        assertEquals(hashes, preferences.values)
        assertEquals(authority, admin.state)
    }

    @Test fun existingLockoutPreventsManagedCredentialUseAndConsumption() {
        var calls = 0
        val vault = PinVault(Preferences(), MemoryAdminStore(), managedRecoveryVerifier = { _, _, _ -> calls++; false })
        vault.set(PinKind.PARENTAL, "3931")
        repeat(PinVault.MAX_ATTEMPTS) { vault.check(PinKind.PARENTAL, "wrong") }
        assertEquals(PinVault.MAX_ATTEMPTS, calls)
        assertTrue(vault.check(PinKind.PARENTAL, "managed-test-input") is PinCheck.LockedOut)
        assertEquals(PinVault.MAX_ATTEMPTS, calls)
    }

    @Test fun managedEnrollmentAndAuthorizationAreNotPortableBackupData() {
        assertTrue(BackupKeys.isSecret("managed_recovery_owner"))
        assertTrue(BackupKeys.isSecret("managed_recovery_device"))
        assertTrue(BackupKeys.isSecret("managed_recovery_consumed"))
        assertEquals(mapOf("buffer_ms" to 5000), BackupKeys.sanitize(mapOf(
            "buffer_ms" to 5000, "managed_recovery_owner" to "private-device-configuration",
            "managed_recovery_device" to "not-portable", "managed_recovery_consumed" to "not-portable",
        )))
    }
}
