package com.youriptv.app

import com.youriptv.app.data.AdminCredential
import com.youriptv.app.data.AdminState
import com.youriptv.app.data.AdminStore

/** Explicit, shared fake persistence for host tests; production never selects it. */
internal class MemoryAdminStore(var state: AdminState? = null) : AdminStore {
    override fun read() = state
    override fun initialize(initial: AdminState): AdminState = state ?: initial.also { state = it }
    override fun replace(credential: AdminCredential): Boolean {
        checkNotNull(state)
        state = AdminState(credential)
        return true
    }
}
