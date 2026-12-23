package com.youriptv.app

import com.youriptv.app.data.AdminMigration
import com.youriptv.app.data.PinCheck
import com.youriptv.app.data.PinKind
import com.youriptv.app.data.PinVault
import com.youriptv.app.data.StringStore
import org.junit.Assert.*
import org.junit.Test

/** Customer delivery uses the same local Admin policy as Play; shared policy tests cover both. */
class CustomerSettingsPinPolicyTest {
    private class Preferences : StringStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(values: Map<String, String?>) {
            values.forEach { (key, value) -> if (value == null) this.values.remove(key) else this.values[key] = value }
        }
    }

    @Test fun freshCustomerNeedsDeliberateLocalAdminSetup() {
        assertTrue(BuildConfig.IS_CUSTOMER_DISTRIBUTION)
        val vault = PinVault(Preferences(), MemoryAdminStore())
        assertTrue(vault.needsAdminSetup())
        assertFalse(vault.hasAdmin())
    }

    @Test fun customSettingsPinNeverBecomesAdminAndSurvivesReconstruction() {
        val prefs = Preferences()
        val authority = MemoryAdminStore()
        val vault = PinVault(prefs, authority)
        vault.set(PinKind.SETTINGS, "7162")
        assertTrue(vault.setAdmin("826431"))
        val reopened = PinVault(prefs, authority)
        assertEquals(PinCheck.Ok, reopened.checkSettingsAccess("7162"))
        assertTrue(reopened.checkAdmin("7162") is PinCheck.Wrong)
        assertEquals(PinCheck.Ok, reopened.checkAdmin("826431"))
    }

    @Test fun existingUpgradeProvenanceIsNotACustomerWideDefault() {
        val prefs = Preferences()
        val authority = MemoryAdminStore()
        prefs.values["play_legacy_admin_allowed"] = "true"
        val vault = PinVault(prefs, authority, { AdminMigration.initialState(prefs.values) })
        assertTrue(vault.needsAdminSetup())
        assertTrue(vault.setAdmin("826431"))
        val reopened = PinVault(prefs, authority, { error("Already initialized") })
        assertEquals(PinCheck.Ok, reopened.checkAdmin("826431"))
    }
}
