package xyz.ianworley.continuarr.settings

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val NAME = "continuarr.test.converter"
private const val NEGATIVE_INT = -42

class SettingConvertersTest {

	private fun <T> assertRoundTrips(key: AppSettingKey<T>, value: T) {
		assertEquals(value, key.parse(key.format(value)))
	}

	@Test
	fun `each stock converter parses what it formats`() {
		assertRoundTrips(stringKey(NAME), "Continuarr")
		assertRoundTrips(intKey(NAME), NEGATIVE_INT)
		assertRoundTrips(booleanKey(NAME), true)
		assertRoundTrips(booleanKey(NAME), false)
		assertRoundTrips(baseUrlKey(NAME), URI("https://plex.tv"))
	}

	@Test
	fun `a boolean key rejects anything but true or false`() {
		assertFailsWith<IllegalArgumentException> { booleanKey(NAME).parse("yes") }
	}

	@Test
	fun `a base URL key rejects a URL the base URL parser refuses`() {
		assertFailsWith<IllegalArgumentException> { baseUrlKey(NAME).parse("ftp://plex.tv") }
	}
}
