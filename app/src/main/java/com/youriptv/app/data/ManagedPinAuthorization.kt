package com.youriptv.app.data

import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey

/**
 * Validates an owner-signed, device-specific credential provisioned by the OS device manager.
 * Key and device identity MUST come from live trusted managed configuration, never this token.
 * No credential is built in. A verified one-time grant still requires atomic replay consumption.
 */
object ManagedPinAuthorization {
    const val SIGNING_DOMAIN = "youriptv-managed-pin-v1"
    const val MAX_CREDENTIAL_LIFETIME_SECONDS = 366L * 24 * 60 * 60
    const val MAX_ONE_TIME_LIFETIME_SECONDS = 900L
    private const val MAX_TIMESTAMP = 999_999_999_999L
    private val identifierPattern = Regex("[A-Za-z0-9_-]{43}")
    private val digestPattern = Regex("[0-9a-f]{64}")
    private val timestampPattern = Regex("[1-9][0-9]{0,11}")
    private val pinPattern = Regex("[0-9]{6,20}")

    enum class Scope { SETTINGS, PARENTAL, BOTH }
    enum class Mode { CREDENTIAL, ONE_TIME }

    data class Grant(
        val authorizationId: String,
        val mode: Mode,
        val ownerKeyId: String,
        val deviceId: String,
        val expiresAtSeconds: Long,
        val issuedAtSeconds: Long,
        val scope: Scope,
    )

    /** Null means no authorization; callers must preserve their normal failed-PIN throttling. */
    fun verify(
        token: String,
        trustedOwnerKey: PublicKey,
        trustedDeviceId: String,
        requestedScope: Scope,
        pin: String,
        nowSeconds: Long,
    ): Grant? = try {
        verifyInternal(token, trustedOwnerKey, trustedDeviceId, requestedScope, pin, nowSeconds)
    } catch (_: Exception) { null }

    private fun verifyInternal(
        token: String,
        key: PublicKey,
        deviceId: String,
        requestedScope: Scope,
        pin: String,
        now: Long,
    ): Grant? {
        if (token.length > 4096 || token.any { it.isWhitespace() } ||
            !validIdentifier(deviceId) || !pinPattern.matches(pin) || now !in 1..MAX_TIMESTAMP) return null
        val keyId = ManagedRecoveryProtocol.ownerKeyId(key) // Also checks RSA size and exponent.
        val parts = token.split('.')
        if (parts.size != 3 || parts[0] != "YRP1") return null
        val payload = ManagedRecoveryProtocol.decodeBase64(parts[1]) ?: return null
        val signed = ManagedRecoveryProtocol.decodeBase64(parts[2]) ?: return null
        if (payload.size > 1024 || payload.any { (it.toInt() and 255) !in 10..126 }) return null
        val fields = payload.toString(Charsets.US_ASCII).split('\n')
        if (fields.size != 12 || fields[0] != "YRP1" || fields[1] != SIGNING_DOMAIN ||
            fields[2] != ManagedRecoveryProtocol.APPLICATION_ID || fields[3] != deviceId ||
            !validIdentifier(fields[4]) || !digestPattern.matches(fields[8]) || fields[8] != keyId ||
            !validIdentifier(fields[9]) || !digestPattern.matches(fields[10])) return null
        val scope = Scope.entries.firstOrNull { it.name == fields[5] } ?: return null
        if (scope != requestedScope && scope != Scope.BOTH) return null
        val issued = timestamp(fields[6]) ?: return null
        val expires = timestamp(fields[7]) ?: return null
        val mode = Mode.entries.firstOrNull { it.name == fields[11] } ?: return null
        val maximumLifetime = if (mode == Mode.ONE_TIME) MAX_ONE_TIME_LIFETIME_SECONDS else MAX_CREDENTIAL_LIFETIME_SECONDS
        if (expires <= issued || expires - issued > maximumLifetime || issued > now + 30 || expires <= now) return null
        val rsa = key as RSAPublicKey
        if (signed.size != (rsa.modulus.bitLength() + 7) / 8) return null
        val signatureValid = Signature.getInstance("SHA256withRSA").run {
            initVerify(key)
            update(payload)
            verify(signed)
        }
        if (!signatureValid) return null
        val expectedHash = hexBytes(fields[10])
        val actualHash = MessageDigest.getInstance("SHA-256").digest(
            "$SIGNING_DOMAIN:$deviceId:${fields[9]}:$pin".toByteArray(Charsets.UTF_8))
        if (!MessageDigest.isEqual(expectedHash, actualHash)) return null
        return Grant(fields[4], mode, keyId, deviceId, expires, issued, scope)
    }

    private fun validIdentifier(text: String): Boolean = identifierPattern.matches(text) &&
        ManagedRecoveryProtocol.decodeBase64(text)?.size == 32
    private fun timestamp(text: String): Long? = if (timestampPattern.matches(text)) text.toLongOrNull() else null
    private fun hexBytes(text: String): ByteArray = ByteArray(text.length / 2) { index ->
        text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}
