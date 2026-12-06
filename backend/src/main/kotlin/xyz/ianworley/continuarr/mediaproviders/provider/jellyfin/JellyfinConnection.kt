package xyz.ianworley.continuarr.mediaproviders.provider.jellyfin

import java.net.URI
import java.security.MessageDigest

private const val CLIENT_NAME = "Continuarr"

// The key sits inside a quoted header parameter, so it must be visible ASCII without a quote or backslash.
private val API_KEY_CHARACTERS = '!'..'~'
private val QUOTED_STRING_SPECIALS = setOf('"', '\\')

class JellyfinConnection(val baseUrl: URI, val apiKey: JellyfinApiKey)

/** Keeps the key out of logs: [toString] hides it, and only [authorizationHeader] and [plaintext] read it. */
class JellyfinApiKey private constructor(private val value: String) {

	/** Jellyfin 12 accepts the key only in the MediaBrowser scheme. */
	fun authorizationHeader(): String = """MediaBrowser Client="$CLIENT_NAME", Token="$value""""

	fun plaintext(): String = value

	/** Compares in constant time, so the response time doesn't show how much of a wrong key was right. */
	fun matches(other: JellyfinApiKey): Boolean =
		MessageDigest.isEqual(value.toByteArray(Charsets.US_ASCII), other.value.toByteArray(Charsets.US_ASCII))

	override fun toString(): String = "JellyfinApiKey(hidden)"

	companion object {
		/** Returns null unless [raw] is non-empty visible ASCII with no quote or backslash. Does not trim. */
		fun parseOrNull(raw: String): JellyfinApiKey? =
			if (raw.isNotEmpty() && raw.all { it in API_KEY_CHARACTERS && it !in QUOTED_STRING_SPECIALS }) JellyfinApiKey(raw) else null
	}
}
