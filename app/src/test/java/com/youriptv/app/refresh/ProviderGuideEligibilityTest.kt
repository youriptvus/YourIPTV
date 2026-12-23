package com.youriptv.app.refresh

import com.youriptv.app.data.HttpException
import com.youriptv.app.data.Playlist
import com.youriptv.app.data.ProviderAccountException
import com.youriptv.app.data.ProviderAccountFailure
import com.youriptv.app.data.SourceType
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class ProviderGuideEligibilityTest {
    private fun failure(error: Throwable, cache: Boolean = false) = RefreshFailure.from(error, false, cache, false).message
    private val rejected = failure(ProviderAccountException(ProviderAccountFailure.REJECTED_CREDENTIALS))
    private fun playlist() = Playlist(1L, "Fixture", SourceType.XTREAM, "http://fixture.invalid",
        username = "fixture-user", password = "fixture-password", lastRefreshError = rejected)

    @Test fun savedRejectionStillBlocksAnInferredGuideAfterTheProfileIsReloaded() {
        val savedError = playlist().lastRefreshError
        val reloaded = playlist().copy(lastRefreshError = savedError)
        assertTrue(ProviderGuideEligibility.blocked(reloaded))
        assertEquals(0L, reloaded.epgLastAttempt)
    }

    @Test fun allFixedAccountFailuresAndRequestRejectionsAreRecognizedWithOrWithoutCacheNotices() {
        val failures = ProviderAccountFailure.entries.map { ProviderAccountException(it) } +
            listOf(HttpException(401, "ignored"), HttpException(403, "ignored"))
        for (error in failures) for (cached in listOf(false, true)) {
            val row = playlist().copy(lastRefreshError = failure(error, cached))
            assertTrue(ProviderGuideEligibility.blocked(row))
        }
    }

    @Test fun aSelectedIndependentGuideRemainsEligibleAfterAccountRejection() {
        val explicit = playlist().copy(epgUrl = "https://guide.fixture.invalid/guide.xml")
        assertFalse(ProviderGuideEligibility.dependsOnAccount(explicit))
        assertFalse(ProviderGuideEligibility.blocked(explicit))
    }

    @Test fun m3uGeneratedFromTheSameAccountHasADependentInferredGuide() {
        val m3u = playlist().copy(type = SourceType.M3U,
            url = "http://fixture.invalid/get.php?username=fixture-user&password=fixture-password")
        assertTrue(ProviderGuideEligibility.dependsOnAccount(m3u))
        assertTrue(ProviderGuideEligibility.blocked(m3u))
        assertFalse(ProviderGuideEligibility.blocked(m3u.copy(epgUrl = "https://guide.fixture.invalid/list.xml")))
    }

    @Test fun ordinaryNetworkFailureAndUnrecognizedHistoricalMessagesDoNotInventAccountRejection() {
        for (message in listOf("", "Playlist update failed.", failure(SocketTimeoutException()), "wrong password from arbitrary text")) {
            assertFalse(ProviderGuideEligibility.blocked(playlist().copy(lastRefreshError = message)))
        }
    }

    @Test fun correctingEachAccountTransportFieldClearsTheOldRejection() {
        val before = playlist()
        val edits = listOf(before.copy(type = SourceType.M3U), before.copy(url = "https://fixture.invalid"),
            before.copy(username = "corrected-user"), before.copy(password = "corrected-password"),
            before.copy(userAgent = "Fixture agent"))
        for (edit in edits) {
            val saved = edit.copy(lastRefreshError = ProviderGuideEligibility.catalogErrorAfterEdit(before, edit))
            assertEquals("", saved.lastRefreshError)
            assertFalse(ProviderGuideEligibility.blocked(saved))
        }
    }

    @Test fun changingOnlyTheNameOrGuideDoesNotEraseTheAccountFailure() {
        val before = playlist()
        for (edit in listOf(before, before.copy(name = "Renamed"), before.copy(epgUrl = "https://guide.fixture.invalid/a.xml"))) {
            assertEquals(rejected, ProviderGuideEligibility.catalogErrorAfterEdit(before, edit))
        }
    }

    @Test fun unrelatedNetworkErrorsAreNotClearedAsThoughTheAccountHadBeenCorrected() {
        val before = playlist().copy(lastRefreshError = failure(SocketTimeoutException()))
        assertEquals(before.lastRefreshError, ProviderGuideEligibility.catalogErrorAfterEdit(before, before.copy(password = "changed")))
    }

    @Test fun aSuccessfulCatalogClearingItsErrorReleasesTheGuideBlock() {
        assertFalse(ProviderGuideEligibility.blocked(playlist().copy(lastRefreshError = "")))
    }

    @Test fun aRetryBeginningOrFailingBeforeAuthenticationDoesNotEraseTheKnownRejection() {
        for (next in listOf("", failure(SocketTimeoutException()))) {
            val persisted = ProviderGuideEligibility.catalogErrorAfterAttempt(rejected, next)
            assertEquals(rejected, persisted)
            assertTrue(ProviderGuideEligibility.blocked(playlist().copy(lastRefreshError = persisted)))
        }
        val expired = failure(ProviderAccountException(ProviderAccountFailure.EXPIRED))
        assertEquals(expired, ProviderGuideEligibility.catalogErrorAfterAttempt(rejected, expired))
    }

    @Test fun aRetryWithoutAKnownAccountFailureCanStillClearOrReplaceThePriorNetworkError() {
        val network = failure(SocketTimeoutException())
        assertEquals("", ProviderGuideEligibility.catalogErrorAfterAttempt(network, ""))
        assertEquals(rejected, ProviderGuideEligibility.catalogErrorAfterAttempt(network, rejected))
    }

    @Test fun blockedInferredGuideDoesNotScheduleRepeatedRecoveryWakes() {
        val now = 1_800_000_000_000L
        val row = playlist().copy(refreshHours = 0, epgLastAttempt = now - 3_600_000L,
            epgLastUpdated = now - 7_200_000L, epgLastError = "Previous guide failure")
        assertNull(RefreshJobScheduler.nextRunAt(listOf(row), emptySet(), setOf(row.id), now))
        val explicit = row.copy(epgUrl = "https://guide.fixture.invalid/a.xml")
        assertNotNull(RefreshJobScheduler.nextRunAt(listOf(explicit), emptySet(), setOf(explicit.id), now))
    }

    @Test fun blockingTheGuideRetainsTheCatalogReauthenticationSchedule() {
        val now = 1_800_000_000_000L
        val row = playlist().copy(lastUpdated = now - 20 * 3_600_000L,
            lastRefreshAttempt = now - 60_000L, refreshHours = 16)
        assertEquals(row.lastRefreshAttempt + RefreshPolicy.RETRY_MS,
            RefreshJobScheduler.nextRunAt(listOf(row), emptySet(), setOf(row.id), now))
    }
}
