package com.youriptv.app.data

import android.content.Context

/** Public Google Play installs never accept private managed-device recovery credentials. */
internal class ManagedPinRecovery(context: Context) {
    fun verify(kind: PinKind, pin: String, adminOnly: Boolean = false): Boolean = false
}
