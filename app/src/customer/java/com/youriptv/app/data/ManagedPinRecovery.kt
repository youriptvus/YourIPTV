package com.youriptv.app.data

import android.content.Context
import android.content.RestrictionsManager
import android.content.SharedPreferences
import java.security.MessageDigest

/**
 * Customer-only, enrolled-device recovery through the existing PIN field.
 * Authority comes only from live Android device/profile-owner restrictions and a signed policy.
 * No PIN, lock, playlist, account, history, or local Admin credential is replaced here.
 */
internal class ManagedPinRecovery(
    private val preferences: SharedPreferences,
    private val configuration: () -> Configuration?,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val policyVerifier: (Configuration, PinKind, String, Long) -> ManagedPinAuthorization.Grant? = ::verifyPolicy,
    private val health: StorageHealth = PROCESS_HEALTH,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE),
        { liveConfiguration(context.applicationContext) },
    )

    data class Configuration(val ownerPublicKey: String, val deviceId: String, val authorization: String)
    class StorageHealth internal constructor(internal var failed: Boolean = false)

    fun verify(kind: PinKind, pin: String, adminOnly: Boolean = false): Boolean = synchronized(LOCK) {
        // The caller requires an existing local PIN. Settings scope also covers its Admin prompt,
        // without replacing the independent saved Admin credential or enrolling a new one.
        if ((adminOnly && kind != PinKind.SETTINGS) || health.failed) return false
        try {
            val current = configuration() ?: return false
            val now = clockSeconds()
            val floor = preferences.getLong(LAST_AUTHORIZED_TIME, 0L)
            if (now < floor - ManagedRecoveryProtocol.CLOCK_SKEW_SECONDS) return false
            val grant = policyVerifier(current, kind, pin, now) ?: return false
            val usedKey = USED_PREFIX + digest("${grant.ownerKeyId}\n${grant.deviceId}\n${grant.authorizationId}")
            if (grant.mode == ManagedPinAuthorization.Mode.ONE_TIME && preferences.getBoolean(usedKey, false)) return false
            // Do not discard old consumption records on key/device reassignment: old config cannot replay an OTP.
            if (grant.mode == ManagedPinAuthorization.Mode.ONE_TIME && !preferences.contains(usedKey) &&
                preferences.all.keys.count { it.startsWith(USED_PREFIX) } >= MAX_CONSUMED) return false
            val changes = linkedMapOf<String, Any>(
                OWNER_KEY_ID to grant.ownerKeyId,
                DEVICE_ID to grant.deviceId,
                LAST_AUTHORIZED_TIME to maxOf(floor, now),
            )
            if (grant.mode == ManagedPinAuthorization.Mode.ONE_TIME) changes[usedKey] = true
            // Exactly one durable transaction binds enrollment and consumes a one-use authorization.
            commit(changes)
        } catch (_: RuntimeException) { false }
    }

    private fun commit(changes: Map<String, Any>): Boolean {
        val old = preferences.all
        val saved = runCatching { edit(changes).commit() }.getOrDefault(false)
        if (saved) return true
        health.failed = true
        // Android updates its memory map even if disk commit returns false. Restore touched values first.
        runCatching { edit(changes.keys.associateWith { old[it] }).commit() }
        return false
    }

    private fun edit(values: Map<String, Any?>): SharedPreferences.Editor = preferences.edit().apply {
        values.forEach { (key, value) -> when (value) {
            null -> remove(key)
            is String -> putString(key, value)
            is Long -> putLong(key, value)
            is Boolean -> putBoolean(key, value)
            else -> error("Unexpected managed authorization preference type")
        } }
    }

    companion object {
        const val OWNER_RESTRICTION = "youriptv_recovery_owner_public_key"
        const val DEVICE_RESTRICTION = "youriptv_recovery_device_id"
        const val AUTHORIZATION_RESTRICTION = "youriptv_recovery_authorization"
        private const val PREFIX = "managed_recovery_"
        private const val OWNER_KEY_ID = PREFIX + "owner_key_id"
        private const val DEVICE_ID = PREFIX + "device_id"
        private const val LAST_AUTHORIZED_TIME = PREFIX + "last_authorized_time"
        private const val USED_PREFIX = PREFIX + "used_"
        private const val MAX_CONSUMED = 1024
        private val LOCK = Any()
        private val PROCESS_HEALTH = StorageHealth()

        private fun liveConfiguration(context: Context): Configuration? = runCatching {
            val manager = context.getSystemService(Context.RESTRICTIONS_SERVICE) as? RestrictionsManager ?: return null
            val restrictions = manager.applicationRestrictions
            val key = restrictions.getString(OWNER_RESTRICTION)?.takeIf { it.isNotBlank() } ?: return null
            val device = restrictions.getString(DEVICE_RESTRICTION)?.takeIf { it.isNotBlank() } ?: return null
            val authorization = restrictions.getString(AUTHORIZATION_RESTRICTION)?.takeIf { it.isNotBlank() } ?: return null
            Configuration(key, device, authorization)
        }.getOrNull()

        private fun verifyPolicy(current: Configuration, kind: PinKind, pin: String, now: Long): ManagedPinAuthorization.Grant? {
            // Standard DER Base64 from the owner tool is normalized to the bounded core codec.
            val key = ManagedRecoveryProtocol.parseOwnerPublicKey(current.ownerPublicKey.trim().trimEnd('=')
                .replace('+', '-').replace('/', '_')) ?: return null
            val scope = if (kind == PinKind.SETTINGS) ManagedPinAuthorization.Scope.SETTINGS else ManagedPinAuthorization.Scope.PARENTAL
            return ManagedPinAuthorization.verify(current.authorization, key, current.deviceId, scope, pin, now)
        }

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
