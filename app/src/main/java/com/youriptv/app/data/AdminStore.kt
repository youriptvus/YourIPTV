package com.youriptv.app.data

/** Device-local Admin authority. Ordinary parental and custom Settings PINs remain separate. */
data class AdminCredential(val salt: String, val hash: String) {
    init {
        require(salt.matches(Regex("[0-9a-f]{32}")) && hash.matches(Regex("[0-9a-f]{64}"))) {
            "Invalid local Admin credential record"
        }
    }
}

data class AdminState(val credential: AdminCredential? = null)

/** Storage errors are unavailable authority, never an absent credential or first-install setup. */
class AdminStorageException(cause: Throwable? = null) : IllegalStateException("Local Admin storage is unavailable", cause)

interface AdminStore {
    /** Null means that no authority record has ever been initialized. Errors must throw. */
    fun read(): AdminState?

    /** Insert once, or return the authority that won a concurrent initialization, after commit. */
    fun initialize(initial: AdminState): AdminState

    /** True only after a committed replacement; false or an exception must retain prior authority. */
    fun replace(credential: AdminCredential): Boolean
}

/** Parent/custom-PIN-only callers cannot accidentally obtain in-memory Admin authority. */
internal object UnconfiguredAdminStore : AdminStore {
    override fun read(): AdminState? = throw AdminStorageException()
    override fun initialize(initial: AdminState): AdminState = throw AdminStorageException()
    override fun replace(credential: AdminCredential): Boolean = false
}
