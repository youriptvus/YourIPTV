package com.youriptv.app.refresh

import android.util.MalformedJsonException
import com.youriptv.app.data.HttpException
import com.youriptv.app.data.InsecureTransportException
import com.youriptv.app.data.InvalidRefreshData
import com.youriptv.app.data.ProviderAccountException
import com.youriptv.app.data.ProviderAccountFailure
import com.youriptv.app.data.StaleRefreshData
import org.json.JSONException
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLException

enum class RefreshFailureKind {
    REJECTED_CREDENTIALS, EXPIRED, DISABLED, BANNED, INACTIVE, INVALID_ACCOUNT,
    REQUEST_REJECTED, ADDRESS, RATE_LIMITED, SERVER, HTTP, OFFLINE, DNS, TIMEOUT,
    CONNECTION, TLS, TRANSPORT, CONFIGURATION_CHANGED, INVALID_DATA, INTERRUPTED, UNKNOWN,
}

/** Safe failure details shared by saved status, UI and scheduling; never interpolates exception text. */
data class RefreshFailure(
    val kind: RefreshFailureKind,
    val message: String,
    val blockDependentEpg: Boolean = false,
) {
    companion object {
        // These fixed messages are also the persisted catalogue-status contract. Keep recognition and
        // presentation together; never infer an account rejection from arbitrary exception/provider text.
        private val accountDetails = mapOf(
            RefreshFailureKind.REJECTED_CREDENTIALS to "The provider rejected the username or password. Check the login details and save again.",
            RefreshFailureKind.EXPIRED to "The provider reports that this account has expired. Contact your provider.",
            RefreshFailureKind.DISABLED to "The provider reports that this account is disabled. Contact your provider.",
            RefreshFailureKind.BANNED to "The provider reports that this account is banned. Contact your provider.",
            RefreshFailureKind.INACTIVE to "The provider reports that this account is inactive. Contact your provider.",
            RefreshFailureKind.INVALID_ACCOUNT to "The provider returned invalid account information. Check the server address or contact your provider.",
            RefreshFailureKind.REQUEST_REJECTED to "The provider rejected the request. Check the login details, account status and provider connection limits.",
        )

        fun persistedAccountFailure(message: String): Boolean = accountDetails.values.any {
            message.startsWith("Playlist update failed. $it")
        }

        fun from(
            error: Throwable,
            guide: Boolean,
            hasUsableCatalog: Boolean,
            hasUsableGuide: Boolean,
            offline: Boolean = false,
        ): RefreshFailure {
            val causes = generateSequence(error) { it.cause }.take(12).toList()
            val account = causes.filterIsInstance<ProviderAccountException>().firstOrNull()
            val http = causes.filterIsInstance<HttpException>().firstOrNull()
            val kind = when {
                account != null -> when (account.reason) {
                    ProviderAccountFailure.REJECTED_CREDENTIALS -> RefreshFailureKind.REJECTED_CREDENTIALS
                    ProviderAccountFailure.EXPIRED -> RefreshFailureKind.EXPIRED
                    ProviderAccountFailure.DISABLED -> RefreshFailureKind.DISABLED
                    ProviderAccountFailure.BANNED -> RefreshFailureKind.BANNED
                    ProviderAccountFailure.INACTIVE -> RefreshFailureKind.INACTIVE
                    ProviderAccountFailure.INVALID_RESPONSE -> RefreshFailureKind.INVALID_ACCOUNT
                }
                http != null -> when (http.code) {
                    401, 403 -> RefreshFailureKind.REQUEST_REJECTED
                    404 -> RefreshFailureKind.ADDRESS
                    429 -> RefreshFailureKind.RATE_LIMITED
                    in 500..599 -> RefreshFailureKind.SERVER
                    else -> RefreshFailureKind.HTTP
                }
                causes.any { it is InsecureTransportException } -> RefreshFailureKind.TRANSPORT
                causes.any { it is SSLException || it is CertificateException } -> RefreshFailureKind.TLS
                causes.any { it is CancellationException } -> RefreshFailureKind.INTERRUPTED
                causes.any { it is StaleRefreshData } -> RefreshFailureKind.CONFIGURATION_CHANGED
                causes.any { it is InvalidRefreshData || it is JSONException || it is MalformedJsonException || it is XmlPullParserException } -> RefreshFailureKind.INVALID_DATA
                offline -> RefreshFailureKind.OFFLINE
                causes.any { it is UnknownHostException } -> RefreshFailureKind.DNS
                causes.any { it is SocketTimeoutException } -> RefreshFailureKind.TIMEOUT
                causes.any { it is InterruptedIOException } -> RefreshFailureKind.INTERRUPTED
                causes.any { it is ConnectException || it is NoRouteToHostException || it is SocketException || it is IOException } -> RefreshFailureKind.CONNECTION
                else -> RefreshFailureKind.UNKNOWN
            }
            val subject = if (guide) "Guide update" else "Playlist update"
            val detail = when (kind) {
                RefreshFailureKind.REJECTED_CREDENTIALS, RefreshFailureKind.EXPIRED, RefreshFailureKind.DISABLED,
                RefreshFailureKind.BANNED, RefreshFailureKind.INACTIVE, RefreshFailureKind.INVALID_ACCOUNT,
                RefreshFailureKind.REQUEST_REJECTED -> accountDetails.getValue(kind)
                RefreshFailureKind.ADDRESS -> "The provider could not find this address. Check the address supplied by your provider."
                RefreshFailureKind.RATE_LIMITED -> "The provider is limiting requests. Wait before trying again."
                RefreshFailureKind.SERVER -> "The provider server reported an error. Try again later."
                RefreshFailureKind.HTTP -> "The provider returned an unsuccessful response. Check the provider address or try again later."
                RefreshFailureKind.OFFLINE -> "No network connection is available. Connect to the internet and try again."
                RefreshFailureKind.DNS -> "The provider server name could not be resolved. Check the address and network connection."
                RefreshFailureKind.TIMEOUT -> "The provider did not respond in time. Try again later."
                RefreshFailureKind.CONNECTION -> "The connection to the provider failed or was interrupted. Check the network connection and try again."
                RefreshFailureKind.TLS -> "The secure connection to the provider could not be verified. Check the device date and provider address, or contact your provider."
                RefreshFailureKind.TRANSPORT -> "The provider address or redirect did not meet the connection requirements. Use the exact HTTP or HTTPS address supplied by your provider."
                RefreshFailureKind.CONFIGURATION_CHANGED -> "The playlist details changed during the update. Save the current details and try again."
                RefreshFailureKind.INVALID_DATA -> if (guide) "The provider returned invalid or unusable guide data." else "The provider returned invalid or unusable playlist data."
                RefreshFailureKind.INTERRUPTED -> "The update was interrupted. Try again when ready."
                RefreshFailureKind.UNKNOWN -> "The update could not be completed. Check the source details and try again."
            }
            val cache = if (guide && hasUsableGuide) " Previously loaded guide data remains available."
                else if (!guide && hasUsableCatalog) " Previously loaded playlist data remains available."
                else ""
            return RefreshFailure(kind, "$subject failed. $detail$cache",
                blockDependentEpg = account != null || http?.code in setOf(401, 403))
        }
    }
}
