package com.youriptv.app

import com.youriptv.app.data.ManagedRecoveryProtocol as Protocol
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ManagedRecoveryProtocolTest {
    private val now = 1_800_000_000L
    private val installation = Protocol.newInstallationId()
    private fun challenge(scope: Protocol.Scope = Protocol.Scope.SETTINGS) =
        Protocol.newChallenge(installation, scope, Protocol.ownerKeyId(owner.public), now)

    private fun token(
        challenge: Protocol.Challenge,
        issued: Long = now,
        expires: Long = now + 600,
        scope: Protocol.Scope = challenge.scope,
        device: String = challenge.installationId,
        nonce: String = challenge.nonce,
        keyId: String = challenge.ownerKeyId,
        domain: String = Protocol.SIGNING_DOMAIN,
        application: String = Protocol.APPLICATION_ID,
    ): String {
        val payload = listOf("YRT1", domain, application, device, nonce, scope.name,
            issued.toString(), expires.toString(), keyId)
            .joinToString("\n").toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(owner.private)
            update(payload)
            sign()
        }
        return "YRT1.${encode(payload)}.${encode(signature)}"
    }

    private fun verify(
        token: String,
        pending: Protocol.Challenge?,
        time: Long = now,
        consume: (Protocol.Challenge) -> Protocol.Consumption = { fail("Invalid token reached persistence"); Protocol.Consumption.APPLIED },
    ) = Protocol.verifyAndConsume(token, pending, owner.public, time, consume)

    @Test fun randomChallengesRoundTripWithExactKeyAndScope() {
        val first = challenge()
        val second = challenge()
        assertNotEquals(first.nonce, second.nonce)
        assertEquals(first, Protocol.parseChallenge(Protocol.encodeChallenge(first)))
        assertEquals(now + 900, first.expiresAtSeconds)
        assertNotEquals(installation, Protocol.newInstallationId())
    }

    @Test fun validAuthorizationsConsumeExactChallengeForEveryScope() {
        for (scope in Protocol.Scope.entries) {
            val pending = challenge(scope)
            var consumed = 0
            assertEquals(Protocol.Result.APPROVED, verify(token(pending), pending) {
                assertEquals(pending, it)
                consumed++
                Protocol.Consumption.APPLIED
            })
            assertEquals(1, consumed)
        }
    }

    @Test fun replayCannotApplyWhenChallengeWasAlreadyConsumedOrReplaced() {
        val original = challenge()
        var stored: Protocol.Challenge? = original
        var applied = 0
        val authorization = token(original)
        fun consume(value: Protocol.Challenge): Protocol.Consumption {
            if (stored != value) return Protocol.Consumption.STALE
            stored = null
            applied++
            return Protocol.Consumption.APPLIED
        }
        assertEquals(Protocol.Result.APPROVED, verify(authorization, original, consume = ::consume))
        assertEquals(Protocol.Result.STALE, verify(authorization, original, consume = ::consume))
        assertEquals(Protocol.Result.NO_CHALLENGE, verify(authorization, stored, consume = ::consume))
        assertEquals(1, applied)
    }

    @Test fun failedAtomicCommitDoesNotApproveRecovery() {
        val pending = challenge()
        assertEquals(Protocol.Result.STORAGE_FAILURE, verify(token(pending), pending) {
            Protocol.Consumption.STORAGE_FAILURE
        })
        assertEquals(Protocol.Result.STORAGE_FAILURE, verify(token(pending), pending) {
            throw IllegalStateException("Store unavailable")
        })
    }

    @Test fun aDifferentInstallationCannotUseTheAuthorization() {
        val pending = challenge()
        assertEquals(Protocol.Result.WRONG_DEVICE,
            verify(token(pending, device = Protocol.newInstallationId()), pending))
    }

    @Test fun aSettingsRequestCannotAuthorizeParentalOrBothRecovery() {
        val pending = challenge()
        assertEquals(Protocol.Result.WRONG_SCOPE, verify(token(pending, scope = Protocol.Scope.PARENTAL), pending))
        assertEquals(Protocol.Result.WRONG_SCOPE, verify(token(pending, scope = Protocol.Scope.BOTH), pending))
        assertEquals(Protocol.Result.WRONG_SCOPE, verify(token(pending, scope = Protocol.Scope.ENROLL), pending))
    }

    @Test fun onlyTheCurrentNonceCanBeUsed() {
        val pending = challenge()
        assertEquals(Protocol.Result.WRONG_CHALLENGE, verify(token(pending, nonce = challenge().nonce), pending))
    }

    @Test fun expiredFutureAndOverlongAuthorizationsAreRejected() {
        val pending = challenge()
        assertEquals(Protocol.Result.EXPIRED, verify(token(pending), pending, now + 600))
        assertEquals(Protocol.Result.EXPIRED, verify(token(pending), pending, now - 31))
        assertEquals(Protocol.Result.EXPIRED, verify(token(pending, issued = now + 31), pending))
        assertEquals(Protocol.Result.INVALID, verify(token(pending, expires = now + 901), pending))
        val shorter = pending.copy(expiresAtSeconds = now + 500)
        assertEquals(Protocol.Result.EXPIRED, verify(token(shorter), shorter))
    }

    @Test fun evenASignedAuthorizationMustMatchThePinnedOwnerKeyId() {
        val pending = challenge()
        assertEquals(Protocol.Result.WRONG_KEY, verify(token(pending, keyId = "a".repeat(64)), pending))
        assertEquals(Protocol.Result.WRONG_KEY,
            verify(token(pending), pending.copy(ownerKeyId = "b".repeat(64))))
    }

    @Test fun tamperedSignatureAndPayloadNeverReachTheStore() {
        val pending = challenge()
        val parts = token(pending).split('.')
        val signature = Base64.getUrlDecoder().decode(parts[2])
        signature[signature.lastIndex] = (signature.last().toInt() xor 1).toByte()
        assertEquals(Protocol.Result.INVALID, verify("YRT1.${parts[1]}.${encode(signature)}", pending))
        val payload = Base64.getUrlDecoder().decode(parts[1]).toString(Charsets.UTF_8)
            .replace((now + 600).toString(), (now + 500).toString()).toByteArray()
        assertEquals(Protocol.Result.INVALID, verify("YRT1.${encode(payload)}.${parts[2]}", pending))
    }

    @Test fun aSignatureFromAnotherProtocolOrApplicationIsRejected() {
        val pending = challenge()
        assertEquals(Protocol.Result.INVALID, verify(token(pending, domain = "unrelated-protocol"), pending))
        assertEquals(Protocol.Result.INVALID, verify(token(pending, application = "com.example.other"), pending))
    }

    @Test fun strictEncodingRejectsPaddingWhitespaceTrailingFieldsAndOversizedInput() {
        val pending = challenge()
        val signed = token(pending)
        for (value in listOf(" $signed", "$signed\n", "$signed.extra", signed.replace("YRT1.", "YRT1.="), "x".repeat(4097))) {
            assertEquals(Protocol.Result.INVALID, verify(value, pending))
        }
        val request = Protocol.encodeChallenge(pending)
        assertNull(Protocol.parseChallenge(" $request"))
        assertNull(Protocol.parseChallenge("$request.extra"))
        assertNull(Protocol.parseChallenge(request.replace(".$now.", ".0$now.")))
        assertNull(Protocol.parseChallenge(request.replace("YRC1.", "YRC1.=")))
    }

    @Test fun ownerPublicKeyRoundTripsPemAndUrlEncodingWithoutPrivateMaterial() {
        val encoded = Protocol.encodedOwnerPublicKey(owner.public)
        assertArrayEquals(owner.public.encoded, Protocol.parseOwnerPublicKey(encoded)!!.encoded)
        val standard = Base64.getEncoder().encodeToString(owner.public.encoded).chunked(64).joinToString("\n")
        val pem = "-----BEGIN PUBLIC KEY-----\n$standard\n-----END PUBLIC KEY-----\n"
        assertArrayEquals(owner.public.encoded, Protocol.parseOwnerPublicKey(pem)!!.encoded)
        assertNull(Protocol.parseOwnerPublicKey("-----BEGIN CERTIFICATE-----\n$standard\n-----END CERTIFICATE-----"))
        assertNull(Protocol.parseOwnerPublicKey("x".repeat(8193)))
    }

    @Test fun ownerKeysBelowTheConfiguredMinimumAreRejected() {
        val unsupported = KeyPairGenerator.getInstance("RSA").run { initialize(2048); generateKeyPair() }
        assertNull(Protocol.parseOwnerPublicKey(encode(unsupported.public.encoded)))
        try {
            Protocol.ownerKeyId(unsupported.public)
            fail("Unsupported key must not be accepted")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun incompleteChallengeAndBoundaryClockFailClosed() {
        val pending = challenge()
        assertEquals(Protocol.Result.INVALID, verify(token(pending), pending.copy(nonce = "invalid")))
        assertEquals(Protocol.Result.INVALID, verify(token(pending), pending, 0))
        assertEquals(Protocol.Result.EXPIRED, verify(token(pending), pending, pending.expiresAtSeconds))
    }

    private fun encode(value: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(value)

    companion object {
        private val owner by lazy { KeyPairGenerator.getInstance("RSA").run { initialize(3072); generateKeyPair() } }
    }
}
