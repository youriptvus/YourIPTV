package com.youriptv.app

import android.content.ContextWrapper
import com.youriptv.app.data.ManagedPinRecovery
import com.youriptv.app.data.PinKind
import org.junit.Assert.assertFalse
import org.junit.Test

class PublicPlayManagedRecoveryTest {
    @Test fun publicDistributionCannotAuthorizeManagedRecoveryInAnyPinField() {
        val recovery = ManagedPinRecovery(ContextWrapper(null))
        for (kind in PinKind.entries) {
            for (adminOnly in listOf(false, true)) {
                assertFalse(recovery.verify(kind, "82461397", adminOnly))
            }
        }
    }
}
