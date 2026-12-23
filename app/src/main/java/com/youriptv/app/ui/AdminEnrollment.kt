package com.youriptv.app.ui

import com.youriptv.app.data.AdminStorageException

/** A protected action may continue only after the new local authority is durably committed. */
object AdminEnrollment {
    fun finish(save: () -> Boolean, onFailure: () -> Unit, onSaved: () -> Unit) {
        val saved = try { save() } catch (_: AdminStorageException) { false }
        if (saved) onSaved() else onFailure()
    }
}
