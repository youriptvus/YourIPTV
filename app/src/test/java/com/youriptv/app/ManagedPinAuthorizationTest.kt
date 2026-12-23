package com.youriptv.app

import com.youriptv.app.data.ManagedPinAuthorization as Authorization
import com.youriptv.app.data.ManagedRecoveryProtocol as Protocol
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ManagedPinAuthorizationTest {
    private val now = 1_800_000_000L
    private val device = Protocol.newInstallationId()
    private val pin = "93827416" // Test-only credential, never compiled into application source.
    private fun signed(
        scope: Authorization.Scope = Authorization.Scope.BOTH,
        mode: Authorization.Mode = Authorization.Mode.CREDENTIAL,
        deviceId: String = device,
        issued: Long = now,
        expires: Long = now + 600,
        domain: String = Authorization.SIGNING_DOMAIN,
        application: String = Protocol.APPLICATION_ID,
        credential: String = pin,
        keyId: String = Protocol.ownerKeyId(owner.public),
        authorizationId: String = Protocol.newInstallationId(),
        salt: String = Protocol.newInstallationId(),
    ): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(
            "${Authorization.SIGNING_DOMAIN}:$deviceId:$salt:$credential".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val payload = listOf("YRP1", domain, application, deviceId, authorizationId, scope.name,
            issued.toString(), expires.toString(), keyId, salt, digest, mode.name)
            .joinToString("\n").toByteArray(Charsets.US_ASCII)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(owner.private)
            update(payload)
            sign()
        }
        return "YRP1.${encode(payload)}.${encode(signature)}"
    }

    private fun verify(
        token: String,
        scope: Authorization.Scope = Authorization.Scope.SETTINGS,
        credential: String = pin,
        time: Long = now,
        deviceId: String = device,
    ) = Authorization.verify(token, owner.public, deviceId, scope, credential, time)

    @Test fun scopedCredentialVerifiesOnlyItsDeviceKeyAndIntendedProtection() {
        val settings = signed(scope = Authorization.Scope.SETTINGS)
        assertNotNull(verify(settings))
        assertNull(verify(settings, Authorization.Scope.PARENTAL))
        assertNull(verify(settings, Authorization.Scope.BOTH))
        assertNull(verify(settings, deviceId = Protocol.newInstallationId()))
        assertNull(verify(signed(keyId = "a".repeat(64))))
    }

    @Test fun bothScopeAuthorizesEachProtectionAndReturnsReplayMetadata() {
        val id = Protocol.newInstallationId()
        val token = signed(mode = Authorization.Mode.ONE_TIME, authorizationId = id)
        val settings = verify(token)!!
        assertEquals(id, settings.authorizationId)
        assertEquals(Authorization.Mode.ONE_TIME, settings.mode)
        assertEquals(Protocol.ownerKeyId(owner.public), settings.ownerKeyId)
        assertEquals(device, settings.deviceId)
        assertEquals(now + 600, settings.expiresAtSeconds)
        assertEquals(now, settings.issuedAtSeconds)
        assertNotNull(verify(token, Authorization.Scope.PARENTAL))
    }

    @Test fun incorrectShortLongAndNonAsciiCredentialsFail() {
        val token = signed()
        for (wrong in listOf("00000000", "12345", "1".repeat(21), "１２３４５６", "$pin ")) {
            assertNull(verify(token, credential = wrong))
        }
        assertNotNull(verify(signed(credential = "123456"), credential = "123456"))
        assertNotNull(verify(signed(credential = "1".repeat(20)), credential = "1".repeat(20)))
    }

    @Test fun modeSpecificLifetimesAndClockSkewAreEnforced() {
        assertNotNull(verify(signed(mode = Authorization.Mode.ONE_TIME, expires = now + 900)))
        assertNull(verify(signed(mode = Authorization.Mode.ONE_TIME, expires = now + 901)))
        assertNotNull(verify(signed(expires = now + Authorization.MAX_CREDENTIAL_LIFETIME_SECONDS)))
        assertNull(verify(signed(expires = now + Authorization.MAX_CREDENTIAL_LIFETIME_SECONDS + 1)))
        assertNull(verify(signed(), time = now + 600))
        assertNull(verify(signed(), time = now - 31))
        assertNull(verify(signed(issued = now + 31)))
        assertNull(verify(signed(expires = now)))
    }

    @Test fun validSignaturesCannotCrossTheProtocolOrAppBoundary() {
        assertNull(verify(signed(domain = "unrelated-domain")))
        assertNull(verify(signed(application = "com.example.other")))
        assertNull(verify(signed(salt = "invalid")))
        assertNull(verify(signed(authorizationId = "invalid")))
    }

    @Test fun modifiedPayloadAndSignatureFailWithoutGrant() {
        val parts = signed().split('.')
        val signature = Base64.getUrlDecoder().decode(parts[2])
        signature[0] = (signature[0].toInt() xor 1).toByte()
        assertNull(verify("YRP1.${parts[1]}.${encode(signature)}"))
        val payload = Base64.getUrlDecoder().decode(parts[1]).toString(Charsets.US_ASCII)
            .replace((now + 600).toString(), (now + 500).toString()).toByteArray()
        assertNull(verify("YRP1.${encode(payload)}.${parts[2]}"))
    }

    @Test fun malformedAndUnboundedInputFailsClosed() {
        val token = signed()
        for (value in listOf(" $token", "$token\n", "$token.extra", token.replace("YRP1.", "YRP1.="), "x".repeat(4097))) {
            assertNull(verify(value))
        }
        assertNull(verify(token, time = 0))
        assertNull(verify(token, deviceId = "invalid"))
        assertNull(Authorization.verify(token, owner.public, device, Authorization.Scope.SETTINGS, pin, Long.MAX_VALUE))
    }

    private fun encode(value: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    companion object {
        private val owner by lazy { KeyPairGenerator.getInstance("RSA").run { initialize(3072); generateKeyPair() } }
    }
}
