package com.youriptv.app

import com.youriptv.app.data.PinCheck
import com.youriptv.app.data.AdminMigration
import com.youriptv.app.data.PinVault
import com.youriptv.app.data.StringStore
import com.youriptv.app.distribution.DistributionHooks
import org.junit.Assert.*
import org.junit.Test

/** Exercise delivery hooks without splitting device-local Admin authority by distribution. */
class DistributionBoundaryTest {
    private class Store : StringStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(values: Map<String, String?>) {
            values.forEach { (key, value) -> if (value == null) this.values.remove(key) else this.values[key] = value }
        }
    }

    @Test fun onlyCustomerCompilationContainsUpdaterAndProviderImplementations() {
        val loader = javaClass.classLoader
        for (name in listOf("updates.AppUpdates", "updates.UpdateTransport", "ui.AppUpdateActivity", "ui.YourIptvLogin")) {
            val present = runCatching { Class.forName("com.youriptv.app.$name", false, loader) }.isSuccess
            assertEquals("Unexpected executable delivery code: $name", BuildConfig.IS_CUSTOMER_DISTRIBUTION, present)
        }
        val updateFields = BuildConfig::class.java.declaredFields.map { it.name }.filter { it.startsWith("UPDATE_") }.toSet()
        assertEquals(if (BuildConfig.IS_CUSTOMER_DISTRIBUTION) setOf("UPDATE_MANIFEST_URL", "UPDATE_BACKUP_MANIFEST_URL",
            "UPDATE_TEST_ORIGIN", "UPDATE_TEST_BACKUP_ORIGIN") else emptySet<String>(), updateFields)
        assertEquals(BuildConfig.IS_CUSTOMER_DISTRIBUTION, DistributionHooks.playlistPreset != null)
    }

    @Test fun freshDefaultVaultUsesTheSelectedDistributionWithoutChangingOrdinaryPinStorage() {
        val vault = PinVault(Store(), MemoryAdminStore())
        assertTrue(vault.needsAdminSetup())
        assertFalse(vault.hasAdmin())
    }

    @Test fun localAdminAuthoritySurvivesReconstructionWithoutDistributionDefaults() {
        val store = Store()
        val authority = MemoryAdminStore()
        val play = PinVault(store, authority)
        assertTrue(play.setAdmin("846275"))
        assertEquals(PinCheck.Ok, play.checkAdmin("846275"))
        val customer = PinVault(store, authority)
        assertFalse(customer.needsAdminSetup())
        assertEquals(PinCheck.Ok, customer.checkAdmin("846275"))
        assertEquals(PinCheck.Ok, play.checkAdmin("846275"))
    }

    @Test fun historicPreferenceFlagsCannotCreateAdminAuthority() {
        val store = Store()
        val play = PinVault(store, MemoryAdminStore())
        assertTrue(play.needsAdminSetup())
        assertTrue(store.values.isEmpty())
        store.put(mapOf("play_legacy_admin_allowed" to "true"))
        val upgrade = PinVault(store, MemoryAdminStore(), { AdminMigration.initialState(store.values) })
        assertTrue(upgrade.needsAdminSetup())
        assertFalse(upgrade.hasAdmin())
    }
}
