package com.youriptv.app.data

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.Locale

enum class ProviderAccountFailure {
    REJECTED_CREDENTIALS, EXPIRED, DISABLED, BANNED, INACTIVE, INVALID_RESPONSE,
}

/** Fixed messages only: provider bodies, credentials and URLs must not enter exceptions or logs. */
class ProviderAccountException(val reason: ProviderAccountFailure) : IOException(when (reason) {
    ProviderAccountFailure.REJECTED_CREDENTIALS -> "The provider rejected the username or password."
    ProviderAccountFailure.EXPIRED -> "The provider reports that this account has expired."
    ProviderAccountFailure.DISABLED -> "The provider reports that this account is disabled."
    ProviderAccountFailure.BANNED -> "The provider reports that this account is banned."
    ProviderAccountFailure.INACTIVE -> "The provider reports that this account is inactive."
    ProviderAccountFailure.INVALID_RESPONSE -> "The provider returned invalid account information."
})

data class ProviderAccountInfo(
    val status: String,
    val maxConnections: Int,
    val expiresAtMs: Long,
    val serverTimezone: String,
)

object ProviderAccount {
    /** Validate account access before requesting categories, media or the dependent guide. */
    fun parse(response: String): ProviderAccountInfo {
        val document = try {
            val tokens = JSONTokener(response)
            val value = tokens.nextValue()
            if (value !is JSONObject || tokens.nextClean() != '\u0000') invalid()
            value
        } catch (_: JSONException) {
            // JSON exception messages can contain the original response, including credentials.
            invalid()
        }
        val user = document.optJSONObject("user_info") ?: invalid()
        if (user.has("status") && !user.isNull("status") && user.opt("status") !is String) invalid()
        val status = scalar(user, "status")?.trim().orEmpty()
        val normalizedStatus = status.lowercase(Locale.ROOT)
        // An explicit account status is authoritative even when a panel also reports auth=0.
        when (normalizedStatus) {
            "expired" -> fail(ProviderAccountFailure.EXPIRED)
            "disabled" -> fail(ProviderAccountFailure.DISABLED)
            "banned" -> fail(ProviderAccountFailure.BANNED)
            "inactive" -> fail(ProviderAccountFailure.INACTIVE)
        }
        when (scalar(user, "auth")?.trim()) {
            "0" -> fail(ProviderAccountFailure.REJECTED_CREDENTIALS)
            "1" -> Unit
            else -> invalid()
        }
        if (normalizedStatus.isNotEmpty() && normalizedStatus != "active") invalid()
        // Do not guess that an authenticated account has expired from its clock or optional expiry field.
        val expirySeconds = scalar(user, "exp_date")?.toLongOrNull() ?: 0L
        val expires = if (expirySeconds in 1..Long.MAX_VALUE / 1000L) expirySeconds * 1000L else 0L
        return ProviderAccountInfo(
            status = if (normalizedStatus == "active") "Active" else "",
            maxConnections = scalar(user, "max_connections")?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            expiresAtMs = expires,
            serverTimezone = document.optJSONObject("server_info")?.let { scalar(it, "timezone") }?.trim().orEmpty(),
        )
    }

    private fun scalar(value: JSONObject, key: String): String? = when (val field = value.opt(key)) {
        is String -> field
        is Number -> field.toString()
        else -> null
    }

    private fun invalid(): Nothing = fail(ProviderAccountFailure.INVALID_RESPONSE)
    private fun fail(reason: ProviderAccountFailure): Nothing = throw ProviderAccountException(reason)
}
