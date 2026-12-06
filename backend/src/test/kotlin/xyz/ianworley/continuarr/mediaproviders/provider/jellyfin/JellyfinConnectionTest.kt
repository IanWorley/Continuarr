package xyz.ianworley.continuarr.mediaproviders.provider.jellyfin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val VALID_API_KEY = "test-api-key"
private const val EXPECTED_AUTHORIZATION = """MediaBrowser Client="Continuarr", Token="$VALID_API_KEY""""
private const val EMPTY_API_KEY = ""
private const val BLANK_API_KEY = " "
private const val API_KEY_WITH_LINE_BREAK = "0123456789abcdef\n"
private const val API_KEY_WITH_QUOTE = "0123456789\"abcdef"

class JellyfinConnectionTest {

	@Test
	fun `a valid API key goes into a MediaBrowser authorization header`() {
		assertEquals(EXPECTED_AUTHORIZATION, JellyfinApiKey.parseOrNull(VALID_API_KEY)?.authorizationHeader())
	}

	@Test
	fun `an empty API key is rejected`() {
		assertNull(JellyfinApiKey.parseOrNull(EMPTY_API_KEY))
	}

	@Test
	fun `a blank API key is rejected`() {
		assertNull(JellyfinApiKey.parseOrNull(BLANK_API_KEY))
	}

	@Test
	fun `an API key with a line break is rejected`() {
		assertNull(JellyfinApiKey.parseOrNull(API_KEY_WITH_LINE_BREAK))
	}

	@Test
	fun `an API key with a quote is rejected`() {
		assertNull(JellyfinApiKey.parseOrNull(API_KEY_WITH_QUOTE))
	}
}
