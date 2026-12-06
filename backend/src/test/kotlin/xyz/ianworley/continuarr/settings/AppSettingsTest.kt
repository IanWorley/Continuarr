package xyz.ianworley.continuarr.settings

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals

private const val PAGE_SIZE = "continuarr.test.page-size"
private const val PAGE_SIZE_VALUE = 25
private const val BASE_URL = "continuarr.test.base-url"

/** A fake like the one a caller's test would pass in place of the database. */
private class FakeAppSettings(private val values: Map<String, Any>) : AppSettings {

	override fun <T : Any> get(key: String, type: Class<T>): T = type.cast(values.getValue(key))
}

class AppSettingsTest {

	@Test
	fun `get with a type argument asks the settings for that type`() {
		val settings = FakeAppSettings(mapOf(PAGE_SIZE to PAGE_SIZE_VALUE, BASE_URL to URI("http://localhost:32400")))

		assertEquals(PAGE_SIZE_VALUE, settings.get<Int>(PAGE_SIZE))
		assertEquals(URI("http://localhost:32400"), settings.get<URI>(BASE_URL))
	}
}
