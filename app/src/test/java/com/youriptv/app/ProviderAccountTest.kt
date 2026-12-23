package com.youriptv.app

import com.youriptv.app.data.ProviderAccount
import com.youriptv.app.data.ProviderAccountException
import com.youriptv.app.data.ProviderAccountFailure
import org.junit.Assert.*
import org.junit.Test

class ProviderAccountTest {
    private fun failure(body: String): ProviderAccountException =
        assertThrows(ProviderAccountException::class.java) { ProviderAccount.parse(body) }

    @Test fun numericAndStringAuthenticationAllowAValidAccount() {
        for (auth in listOf("1", "\"1\"")) {
            val account = ProviderAccount.parse("""{"user_info":{"auth":$auth,"status":"Active","max_connections":"2","exp_date":"1800000000"},"server_info":{"timezone":" UTC "}}""")
            assertEquals("Active", account.status)
            assertEquals(2, account.maxConnections)
            assertEquals(1_800_000_000_000L, account.expiresAtMs)
            assertEquals("UTC", account.serverTimezone)
        }
    }

    @Test fun explicitAuthenticationRejectionHasItsOwnType() {
        for (auth in listOf("0", "\"0\"")) {
            val error = failure("""{"user_info":{"auth":$auth}}""")
            assertEquals(ProviderAccountFailure.REJECTED_CREDENTIALS, error.reason)
            assertNull(error.cause)
        }
    }

    @Test fun reportedAccountStatusesAreRejectedEvenWhenAuthenticationSaysOne() {
        val cases = mapOf(
            "Expired" to ProviderAccountFailure.EXPIRED,
            " disabled " to ProviderAccountFailure.DISABLED,
            "BANNED" to ProviderAccountFailure.BANNED,
            "Inactive" to ProviderAccountFailure.INACTIVE,
        )
        for ((status, expected) in cases) for (auth in listOf(0, 1)) {
            assertEquals(expected, failure("""{"user_info":{"auth":$auth,"status":"$status"}}""").reason)
        }
    }

    @Test fun authenticatedPanelsMayOmitOptionalAccountMetadata() {
        val account = ProviderAccount.parse("""{"user_info":{"auth":1}}""")
        assertEquals("", account.status)
        assertEquals(0, account.maxConnections)
        assertEquals(0L, account.expiresAtMs)
        assertEquals("", account.serverTimezone)
    }

    @Test fun anExpiryTimestampDoesNotOverrideExplicitActiveAccessOrInventAStatus() {
        for (status in listOf("", ",\"status\":\"Active\"")) {
            assertEquals(1000L, ProviderAccount.parse("""{"user_info":{"auth":1,"exp_date":"1"$status}}""").expiresAtMs)
        }
    }

    @Test fun missingOrMalformedAuthenticationCannotSilentlyBecomeAuthenticated() {
        for (fields in listOf("", "\"auth\":null", "\"auth\":true", "\"auth\":[]", "\"auth\":{}", "\"auth\":2", "\"auth\":\"yes\"")) {
            assertEquals(ProviderAccountFailure.INVALID_RESPONSE, failure("""{"user_info":{$fields}}""").reason)
        }
        assertEquals(ProviderAccountFailure.INVALID_RESPONSE, failure("""{"user_info":{"status":"Active"}}""").reason)
    }

    @Test fun malformedOrMissingAccountDocumentsAreNotAuthenticationRejections() {
        for (body in listOf("", "<html>Provider error</html>", "[]", "null", "{}", "{\"user_info\":null}", "{\"user_info\":[]}", "{\"user_info\":", "{\"user_info\":{\"auth\":1}} {}", "{\"user_info\":{\"auth\":1}} trailing")) {
            assertEquals(ProviderAccountFailure.INVALID_RESPONSE, failure(body).reason)
        }
    }

    @Test fun unknownOrMalformedStatusesAreNotMisreportedAsWrongPassword() {
        for (status in listOf("\"Unexpected provider text\"", "{}", "[]", "1", "true")) {
            assertEquals(ProviderAccountFailure.INVALID_RESPONSE, failure("""{"user_info":{"auth":1,"status":$status}}""").reason)
        }
    }

    @Test fun extremeOrInvalidOptionalNumbersCannotOverflowStoredMetadata() {
        for (expiry in listOf("9223372036854775807", "-1", "not-a-number")) {
            val account = ProviderAccount.parse("""{"user_info":{"auth":1,"exp_date":"$expiry","max_connections":"-4"}}""")
            assertEquals(0L, account.expiresAtMs)
            assertEquals(0, account.maxConnections)
        }
    }

    @Test fun malformedProviderTextIsNeverCopiedIntoTheExceptionOrItsCause() {
        val privateValue = "https://fixture.invalid/player_api.php?username=private-user&password=private-password"
        for (body in listOf(privateValue, "{\"user_info\":{\"auth\":\"$privateValue\"}}", "{\"user_info\":{\"auth\":1,\"status\":\"$privateValue\"}}")) {
            val error = failure(body)
            assertFalse(error.toString().contains(privateValue))
            assertFalse(error.toString().contains("private-password"))
            assertNull(error.cause)
        }
    }
}
