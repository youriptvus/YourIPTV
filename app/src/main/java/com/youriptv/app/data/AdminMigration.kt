package com.youriptv.app.data

/** One-time import from the pre-transactional local security preferences. */
object AdminMigration {
    fun initialState(snapshot: Map<String, *>): AdminState = try {
        val salt = snapshot["admin_pin_salt"]
        val hash = snapshot["admin_pin_hash"]
        if (salt != null || hash != null) {
            check(salt is String && hash is String) { "Incomplete local Admin credential" }
            AdminState(AdminCredential(salt, hash))
        } else {
            // Historic shared-authorization flags never create local Admin authority.
            AdminState()
        }
    } catch (error: RuntimeException) {
        if (error is AdminStorageException) throw error
        throw AdminStorageException(error)
    }
}
