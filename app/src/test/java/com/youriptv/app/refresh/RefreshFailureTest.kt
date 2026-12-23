package com.youriptv.app.refresh

import com.youriptv.app.data.HttpException
import com.youriptv.app.data.InsecureTransportException
import com.youriptv.app.data.InvalidRefreshData
import com.youriptv.app.data.ProviderAccountException
import com.youriptv.app.data.ProviderAccountFailure
import com.youriptv.app.data.StaleRefreshData
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLHandshakeException

class RefreshFailureTest {
    private val privateText = "http://fixture.invalid/player_api.php?username=private-user&password=private-password"
    private fun map(error: Throwable, guide: Boolean = false, catalog: Boolean = false, epg: Boolean = false, offline: Boolean = false) =
        RefreshFailure.from(error, guide, catalog, epg, offline)

    @Test fun accountFailuresStopDependentGuideAndNeverPromiseAnAutomaticRetry() {
        val expected = mapOf(
            ProviderAccountFailure.REJECTED_CREDENTIALS to RefreshFailureKind.REJECTED_CREDENTIALS,
            ProviderAccountFailure.EXPIRED to RefreshFailureKind.EXPIRED,
            ProviderAccountFailure.DISABLED to RefreshFailureKind.DISABLED,
            ProviderAccountFailure.BANNED to RefreshFailureKind.BANNED,
            ProviderAccountFailure.INACTIVE to RefreshFailureKind.INACTIVE,
            ProviderAccountFailure.INVALID_RESPONSE to RefreshFailureKind.INVALID_ACCOUNT,
        )
        for ((reason, kind) in expected) {
            val failure = map(ProviderAccountException(reason))
            assertEquals(kind, failure.kind)
            assertTrue(failure.blockDependentEpg)
            assertFalse(failure.message.contains("will retry", true))
            assertFalse(failure.message.contains("remains available", true))
        }
    }

    @Test fun requestRejectionDoesNotAssertThatThePasswordIsWrong() {
        for (code in listOf(401, 403)) {
            val failure = map(HttpException(code, privateText))
            assertEquals(RefreshFailureKind.REQUEST_REJECTED, failure.kind)
            assertTrue(failure.blockDependentEpg)
            assertTrue(failure.message.contains("account status"))
            assertTrue(failure.message.contains("connection limits"))
            assertFalse(failure.message.contains("wrong password"))
            assertFalse(failure.message.contains(privateText))
        }
    }

    @Test fun eachHttpFailureGivesAnActionAppropriateToItsActualStatus() {
        val expected = mapOf(404 to RefreshFailureKind.ADDRESS, 429 to RefreshFailureKind.RATE_LIMITED,
            500 to RefreshFailureKind.SERVER, 503 to RefreshFailureKind.SERVER, 418 to RefreshFailureKind.HTTP)
        for ((code, kind) in expected) {
            val failure = map(HttpException(code, privateText))
            assertEquals(kind, failure.kind)
            assertFalse(failure.blockDependentEpg)
            assertFalse(failure.message.contains(privateText))
        }
    }

    @Test fun networkAndFormatFailuresRemainDistinctAndCredentialSafe() {
        val expected = listOf(
            UnknownHostException(privateText) to RefreshFailureKind.DNS,
            SocketTimeoutException(privateText) to RefreshFailureKind.TIMEOUT,
            ConnectException(privateText) to RefreshFailureKind.CONNECTION,
            NoRouteToHostException(privateText) to RefreshFailureKind.CONNECTION,
            SocketException(privateText) to RefreshFailureKind.CONNECTION,
            IOException(privateText) to RefreshFailureKind.CONNECTION,
            SSLHandshakeException(privateText) to RefreshFailureKind.TLS,
            CertificateException(privateText) to RefreshFailureKind.TLS,
            InsecureTransportException(privateText) to RefreshFailureKind.TRANSPORT,
            InvalidRefreshData(privateText) to RefreshFailureKind.INVALID_DATA,
            JSONException(privateText) to RefreshFailureKind.INVALID_DATA,
            InterruptedIOException(privateText) to RefreshFailureKind.INTERRUPTED,
            CancellationException(privateText) to RefreshFailureKind.INTERRUPTED,
            IllegalStateException(privateText) to RefreshFailureKind.UNKNOWN,
        )
        for ((error, kind) in expected) {
            val failure = map(error)
            assertEquals(kind, failure.kind)
            assertFalse(failure.blockDependentEpg)
            assertFalse(failure.message.contains(privateText))
            assertFalse(failure.message.contains("private-password"))
        }
    }

    @Test fun aWrappingExceptionDoesNotHideTheActualSafeFailure() {
        val failure = map(IOException(privateText, ProviderAccountException(ProviderAccountFailure.EXPIRED)))
        assertEquals(RefreshFailureKind.EXPIRED, failure.kind)
        assertTrue(failure.blockDependentEpg)
        assertFalse(failure.message.contains(privateText))
    }

    @Test fun cachedDataIsMentionedOnlyForTheCorrespondingUsableData() {
        val error = UnknownHostException(privateText)
        assertFalse(map(error).message.contains("remains available"))
        assertFalse(map(error, epg = true).message.contains("remains available"))
        assertTrue(map(error, catalog = true).message.contains("Previously loaded playlist data remains available."))
        assertFalse(map(error, guide = true, catalog = true).message.contains("remains available"))
        assertTrue(map(error, guide = true, epg = true).message.contains("Previously loaded guide data remains available."))
    }

    @Test fun anOfflineHintDoesNotHideAuthoritativeAccountOrSecurityFailures() {
        assertEquals(RefreshFailureKind.OFFLINE, map(UnknownHostException(privateText), offline = true).kind)
        assertEquals(RefreshFailureKind.OFFLINE, map(Exception(privateText), offline = true).kind)
        assertEquals(RefreshFailureKind.REJECTED_CREDENTIALS,
            map(ProviderAccountException(ProviderAccountFailure.REJECTED_CREDENTIALS), offline = true).kind)
        assertEquals(RefreshFailureKind.TLS, map(SSLHandshakeException(privateText), offline = true).kind)
        assertEquals(RefreshFailureKind.REQUEST_REJECTED, map(HttpException(403, privateText), offline = true).kind)
    }

    @Test fun configurationChangesAreExplainedWithoutClaimingUnusableOldAccountData() {
        val absent = map(StaleRefreshData())
        assertEquals(RefreshFailureKind.CONFIGURATION_CHANGED, absent.kind)
        assertTrue(absent.message.contains("details changed"))
        assertFalse(absent.message.contains("remains available"))
        assertTrue(map(StaleRefreshData(), catalog = true).message.contains("Previously loaded playlist data remains available."))
    }

    @Test fun invalidGuideDataAndInvalidCatalogDataNameTheFailedOperation() {
        val catalog = map(InvalidRefreshData(privateText))
        val guide = map(InvalidRefreshData(privateText), guide = true)
        assertTrue(catalog.message.startsWith("Playlist update failed."))
        assertTrue(catalog.message.contains("playlist data"))
        assertTrue(guide.message.startsWith("Guide update failed."))
        assertTrue(guide.message.contains("guide data"))
    }
}
