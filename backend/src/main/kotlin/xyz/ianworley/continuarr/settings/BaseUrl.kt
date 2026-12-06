package xyz.ianworley.continuarr.settings

import java.net.URI

private val URL_SCHEMES = setOf("http", "https")
private const val NO_PORT = -1
private const val MAX_PORT = 65_535
private val PORTS = 1..MAX_PORT

// RestClient encodes the base URL again, so a percent-escape would reach the server encoded twice, and it
// rejects the other use of '%', an IPv6 zone ID.
private const val PERCENT = '%'

/**
 * Returns null unless [raw] is an absolute http or https URL with a host, a port in range if any, and no
 * query, fragment, user info, or percent sign. Does not trim. The URL is shown back to the admin, so user
 * info is refused rather than stored.
 */
fun parseBaseUrlOrNull(raw: String): URI? {
	val uri = runCatching { URI(raw) }.getOrNull() ?: return null
	return uri.takeIf { PERCENT !in raw && it.isBaseUrl() }
}

fun parseBaseUrl(raw: String): URI = requireNotNull(parseBaseUrlOrNull(raw)) { "Not a valid base URL" }

private fun URI.isBaseUrl(): Boolean = isAbsolute && scheme.lowercase() in URL_SCHEMES && host != null &&
	(port == NO_PORT || port in PORTS) && rawUserInfo == null && rawQuery == null && rawFragment == null
