package xyz.ianworley.continuarr.settings

import xyz.ianworley.continuarr.settings.store.AppSettingRepository
import xyz.ianworley.continuarr.settings.store.AppSettingRow
import java.net.URI
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val PAGE_SIZE_VALUE = 25
private const val POLL_MINUTES = 5L

private const val PAGE_SIZE = "continuarr.test.page-size"
private const val FEATURE_ENABLED = "continuarr.test.feature-enabled"
private const val POLL_INTERVAL = "continuarr.test.poll-interval"
private const val BASE_URL = "continuarr.test.base-url"
private const val DISPLAY_NAME = "continuarr.test.display-name"

private class MapRepository(private val values: Map<String, String>) : AppSettingRepository {

	override fun findByConfigKey(configKey: String): AppSettingRow? = values[configKey]?.let { AppSettingRow(configKey, it) }

	override fun save(row: AppSettingRow): AppSettingRow = error("AppSettings never writes")
}

private fun settingsWith(vararg values: Pair<String, String>) = AppSettings(MapRepository(values.toMap()))

class AppSettingsTest {

	@Test
	fun `get converts the stored string to the type the caller asks for`() {
		val settings = settingsWith(
			PAGE_SIZE to PAGE_SIZE_VALUE.toString(),
			FEATURE_ENABLED to "true",
			POLL_INTERVAL to "PT${POLL_MINUTES}M",
			BASE_URL to "https://plex.tv",
			DISPLAY_NAME to "Continuarr",
		)

		assertEquals(PAGE_SIZE_VALUE, settings.get<Int>(PAGE_SIZE))
		assertEquals(true, settings.get<Boolean>(FEATURE_ENABLED))
		assertEquals(Duration.ofMinutes(POLL_MINUTES), settings.get<Duration>(POLL_INTERVAL))
		assertEquals(URI("https://plex.tv"), settings.get<URI>(BASE_URL))
		assertEquals("Continuarr", settings.get<String>(DISPLAY_NAME))
	}

	@Test
	fun `a missing row throws naming the key`() {
		val error = assertFailsWith<IllegalStateException> { settingsWith().get<Int>(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE)
	}

	@Test
	fun `a value that doesn't convert throws naming the key`() {
		val settings = settingsWith(PAGE_SIZE to "abc", FEATURE_ENABLED to "ture", POLL_INTERVAL to "five", BASE_URL to "not a url")
		val reads = listOf(
			PAGE_SIZE to { settings.get<Int>(PAGE_SIZE) },
			FEATURE_ENABLED to { settings.get<Boolean>(FEATURE_ENABLED) },
			POLL_INTERVAL to { settings.get<Duration>(POLL_INTERVAL) },
			BASE_URL to { settings.get<URI>(BASE_URL) },
		)

		for ((key, read) in reads) {
			val error = assertFailsWith<IllegalStateException>(key) { read() }
			assertContains(error.message.orEmpty(), key)
		}
	}

	@Test
	fun `an empty value throws naming the key`() {
		val error = assertFailsWith<IllegalStateException> { settingsWith(PAGE_SIZE to "").get<Int>(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE)
	}
}
