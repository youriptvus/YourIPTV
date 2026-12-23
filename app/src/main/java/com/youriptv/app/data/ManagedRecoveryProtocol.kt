package com.youriptv.app.data

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec

/**
 * Device-bound, one-use owner authorization. This class never changes a PIN or trusts a new key.
 * The caller authenticates local enrollment and supplies the explicitly approved/enrolled key.
 * [verifyAndConsume] requires persistence and the requested change in one atomic store operation.
 */
object ManagedRecoveryProtocol {
    const val SIGNING_DOMAIN = "youriptv-managed-recovery-v1"
    const val APPLICATION_ID = "com.youriptv.app"
    const val MAX_LIFETIME_SECONDS = 900L
    const val CLOCK_SKEW_SECONDS = 30L
    private const val MAX_TIMESTAMP = 999_999_999_999L
    private const val MAX_TOKEN_LENGTH = 4096
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val keyIdPattern = Regex("[0-9a-f]{64}")
    private val identifierPattern = Regex("[A-Za-z0-9_-]{43}")
    private val timestampPattern = Regex("[1-9][0-9]{0,11}")

    enum class Scope { ENROLL, SETTINGS, PARENTAL, BOTH }

    data class Challenge(
        val installationId: String,
        val nonce: String,
        val scope: Scope,
        val createdAtSeconds: Long,
        val expiresAtSeconds: Long,
        val ownerKeyId: String,
    )

    enum class Consumption { APPLIED, STALE, STORAGE_FAILURE }
    enum class Result {
        APPROVED, NO_CHALLENGE, INVALID, EXPIRED, WRONG_DEVICE, WRONG_SCOPE,
        WRONG_KEY, WRONG_CHALLENGE, STALE, STORAGE_FAILURE,
    }

    /** A fresh random identifier must be stored outside portable backups for each installation. */
    fun newInstallationId(random: SecureRandom = SecureRandom()): String = randomIdentifier(random)

    fun newChallenge(
        installationId: String,
        scope: Scope,
        ownerKeyId: String,
        nowSeconds: Long,
        random: SecureRandom = SecureRandom(),
    ): Challenge {
        require(validIdentifier(installationId) && keyIdPattern.matches(ownerKeyId))
        require(nowSeconds in 1..(MAX_TIMESTAMP - MAX_LIFETIME_SECONDS))
        return Challenge(installationId, randomIdentifier(random), scope, nowSeconds,
            nowSeconds + MAX_LIFETIME_SECONDS, ownerKeyId)
    }

    /** Safe to transfer to the owner tool. It contains no account credentials or PINs. */
    fun encodeChallenge(challenge: Challenge): String {
        require(validChallenge(challenge))
        return listOf("YRC1", challenge.installationId, challenge.nonce, challenge.scope.name,
            challenge.createdAtSeconds.toString(), challenge.expiresAtSeconds.toString(),
            challenge.ownerKeyId).joinToString(".")
    }

    fun parseChallenge(text: String): Challenge? {
        if (text.length > 320 || text.any { it.isWhitespace() }) return null
        val fields = text.split('.')
        if (fields.size != 7 || fields[0] != "YRC1") return null
        val scope = Scope.entries.firstOrNull { it.name == fields[3] } ?: return null
        val created = parseTimestamp(fields[4]) ?: return null
        val expires = parseTimestamp(fields[5]) ?: return null
        return Challenge(fields[1], fields[2], scope, created, expires, fields[6])
            .takeIf(::validChallenge)
    }

    /** SPKI DER encoded with URL-safe Base64, or a standard PUBLIC KEY PEM block. */
    fun parseOwnerPublicKey(text: String): PublicKey? {
        return try {
            if (text.length > 8192) null else {
                val compact = if (text.startsWith("-----BEGIN PUBLIC KEY-----")) {
                    val end = "-----END PUBLIC KEY-----"
                    if (!text.trimEnd().endsWith(end)) return null
                    text.trimEnd().removePrefix("-----BEGIN PUBLIC KEY-----").removeSuffix(end)
                        .filterNot { it.isWhitespace() }.trimEnd('=').replace('+', '-').replace('/', '_')
                } else text.trim()
                val bytes = decodeBase64(compact) ?: return null
                val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes))
                key.takeIf { validOwnerKey(it) && it.encoded.contentEquals(bytes) }
            }
        } catch (_: Exception) { null }
    }

    fun ownerKeyId(key: PublicKey): String {
        require(validOwnerKey(key))
        return MessageDigest.getInstance("SHA-256").digest(key.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun encodedOwnerPublicKey(key: PublicKey): String {
        require(validOwnerKey(key))
        return encodeBase64(key.encoded)
    }

    /**
     * The callback must compare the exact current challenge and atomically consume it together
     * with enrollment/PIN reset. Never clear a challenge separately before applying recovery.
     * An unsuccessful commit must retain the original PINs and return STORAGE_FAILURE.
     */
    fun verifyAndConsume(
        token: String,
        pending: Challenge?,
        enrolledOrApprovedKey: PublicKey,
        nowSeconds: Long,
        consume: (Challenge) -> Consumption,
    ): Result {
        if (pending == null) return Result.NO_CHALLENGE
        if (!validChallenge(pending) || nowSeconds !in 1..MAX_TIMESTAMP) return Result.INVALID
        if (nowSeconds >= pending.expiresAtSeconds || nowSeconds < pending.createdAtSeconds - CLOCK_SKEW_SECONDS) {
            return Result.EXPIRED
        }
        if (!validOwnerKey(enrolledOrApprovedKey) || ownerKeyId(enrolledOrApprovedKey) != pending.ownerKeyId) {
            return Result.WRONG_KEY
        }
        if (token.length > MAX_TOKEN_LENGTH || token.any { it.isWhitespace() }) return Result.INVALID
        val parts = token.split('.')
        if (parts.size != 3 || parts[0] != "YRT1") return Result.INVALID
        val payload = decodeBase64(parts[1]) ?: return Result.INVALID
        val signatureBytes = decodeBase64(parts[2]) ?: return Result.INVALID
        // Payload is deliberately ASCII-only: alternate Unicode/number encodings are rejected.
        if (payload.size > 512 || payload.any { (it.toInt() and 255) !in 10..126 }) return Result.INVALID
        val fields = payload.toString(Charsets.US_ASCII).split('\n')
        if (fields.size != 9 || fields[0] != "YRT1" || fields[1] != SIGNING_DOMAIN ||
            fields[2] != APPLICATION_ID) return Result.INVALID
        if (!validIdentifier(fields[3]) || !validIdentifier(fields[4]) || !keyIdPattern.matches(fields[8])) {
            return Result.INVALID
        }
        val issued = parseTimestamp(fields[6]) ?: return Result.INVALID
        val expires = parseTimestamp(fields[7]) ?: return Result.INVALID
        if (expires <= issued || expires - issued > MAX_LIFETIME_SECONDS) return Result.INVALID
        if (fields[3] != pending.installationId) return Result.WRONG_DEVICE
        if (fields[5] != pending.scope.name) return Result.WRONG_SCOPE
        if (fields[4] != pending.nonce) return Result.WRONG_CHALLENGE
        if (fields[8] != pending.ownerKeyId) return Result.WRONG_KEY
        if (issued > nowSeconds + CLOCK_SKEW_SECONDS || issued < pending.createdAtSeconds - CLOCK_SKEW_SECONDS ||
            expires <= nowSeconds || expires > pending.expiresAtSeconds) return Result.EXPIRED
        val rsa = enrolledOrApprovedKey as RSAPublicKey
        if (signatureBytes.size != (rsa.modulus.bitLength() + 7) / 8) return Result.INVALID
        val verified = try {
            Signature.getInstance("SHA256withRSA").run {
                initVerify(enrolledOrApprovedKey)
                update(payload)
                verify(signatureBytes)
            }
        } catch (_: Exception) { false }
        if (!verified) return Result.INVALID
        return try {
            when (consume(pending)) {
                Consumption.APPLIED -> Result.APPROVED
                Consumption.STALE -> Result.STALE
                Consumption.STORAGE_FAILURE -> Result.STORAGE_FAILURE
            }
        } catch (_: Exception) { Result.STORAGE_FAILURE }
    }

    private fun validOwnerKey(key: PublicKey): Boolean = key is RSAPublicKey &&
        key.modulus.bitLength() in 3072..8192 && key.publicExponent == BigInteger.valueOf(65537L)

    private fun validChallenge(value: Challenge): Boolean =
        validIdentifier(value.installationId) && validIdentifier(value.nonce) &&
            keyIdPattern.matches(value.ownerKeyId) && value.createdAtSeconds in 1..MAX_TIMESTAMP &&
            value.expiresAtSeconds in 1..MAX_TIMESTAMP && value.expiresAtSeconds > value.createdAtSeconds &&
            value.expiresAtSeconds - value.createdAtSeconds <= MAX_LIFETIME_SECONDS

    private fun parseTimestamp(value: String): Long? = if (timestampPattern.matches(value)) value.toLongOrNull() else null
    private fun validIdentifier(value: String): Boolean = identifierPattern.matches(value) && decodeBase64(value)?.size == 32
    private fun randomIdentifier(random: SecureRandom): String = encodeBase64(ByteArray(32).also(random::nextBytes))

    // java.util.Base64 is API26; this bounded codec also works on the customer app's API23 floor.
    internal fun encodeBase64(value: ByteArray): String = buildString {
        var bits = 0
        var count = 0
        for (byte in value) {
            bits = (bits shl 8) or (byte.toInt() and 255)
            count += 8
            while (count >= 6) {
                count -= 6
                append(ALPHABET[(bits ushr count) and 63])
            }
        }
        if (count > 0) append(ALPHABET[(bits shl (6 - count)) and 63])
    }

    internal fun decodeBase64(value: String): ByteArray? {
        if (value.isEmpty() || value.length > 8192 || value.length % 4 == 1) return null
        val output = ByteArray(value.length * 6 / 8)
        var bits = 0
        var count = 0
        var offset = 0
        for (character in value) {
            val next = ALPHABET.indexOf(character)
            if (next < 0) return null
            bits = (bits shl 6) or next
            count += 6
            if (count >= 8) {
                count -= 8
                output[offset++] = (bits ushr count).toByte()
            }
        }
        if (count > 0 && (bits and ((1 shl count) - 1)) != 0) return null
        return output.takeIf { encodeBase64(it) == value }
    }
}
