package com.youriptv.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper

/** One transactional authority record; a failed write never publishes a candidate through a cache. */
class SQLiteAdminStore(context: Context) : AdminStore {
    private val helperDelegate = lazy { object : SQLiteOpenHelper(context.applicationContext,
        context.applicationContext.getDatabasePath("local-admin.db").absolutePath, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE admin_authority (
                id INTEGER PRIMARY KEY CHECK(id=1),
                salt TEXT,
                hash TEXT,
                legacy_allowed INTEGER NOT NULL CHECK(legacy_allowed IN (0,1)),
                CHECK((salt IS NULL AND hash IS NULL) OR
                    (salt IS NOT NULL AND hash IS NOT NULL AND legacy_allowed=0))
            )""".trimIndent())
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            throw SQLiteException("Unsupported local Admin storage version")
        }
    } }
    private val helper get() = helperDelegate.value

    override fun read(): AdminState? = storage { read(helper.readableDatabase) }

    override fun initialize(initial: AdminState): AdminState = storage {
        val db = helper.writableDatabase
        transaction(db) {
            db.insertWithOnConflict("admin_authority", null, values(initial), SQLiteDatabase.CONFLICT_IGNORE)
            read(db) ?: throw SQLiteException("Local Admin initialization was not stored")
        }
    }

    override fun replace(credential: AdminCredential): Boolean = storage {
        val db = helper.writableDatabase
        transaction(db) {
            check(db.update("admin_authority", values(AdminState(credential)), "id=1", null) == 1) {
                "Local Admin authority is not initialized"
            }
            true
        }
    }

    fun close() { if (helperDelegate.isInitialized()) helperDelegate.value.close() }

    private fun read(db: SQLiteDatabase): AdminState? =
        db.query("admin_authority", arrayOf("salt", "hash", "legacy_allowed"), "id=1", null, null, null, null).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val salt = if (cursor.isNull(0)) null else cursor.getString(0)
            val hash = if (cursor.isNull(1)) null else cursor.getString(1)
            val legacy = cursor.getInt(2)
            check(legacy == 0 || legacy == 1) { "Invalid local Admin authority record" }
            val credential = when {
                salt == null && hash == null -> null
                salt != null && hash != null -> AdminCredential(salt, hash)
                else -> throw SQLiteException("Incomplete local Admin authority record")
            }
            // Keep the old column for database compatibility; its value grants no authority.
            AdminState(credential)
        }

    private fun values(state: AdminState) = ContentValues().apply {
        put("id", 1)
        if (state.credential == null) {
            putNull("salt"); putNull("hash")
        } else {
            put("salt", state.credential.salt); put("hash", state.credential.hash)
        }
        put("legacy_allowed", 0)
    }

    private inline fun <T> transaction(db: SQLiteDatabase, action: () -> T): T {
        db.beginTransaction()
        val result: T
        try {
            result = action()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // Do not report success before endTransaction, or read back after a committed replacement.
        return result
    }

    private inline fun <T> storage(action: () -> T): T = try {
        action()
    } catch (error: RuntimeException) {
        throw AdminStorageException(error)
    }
}
