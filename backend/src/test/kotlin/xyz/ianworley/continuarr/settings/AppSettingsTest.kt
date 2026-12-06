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

private val PAGE_SIZE = appSettingKey<Int>("continuarr.test.page-size")
private val FEATURE_ENABLED = appSettingKey<Boolean>("continuarr.test.feature-enabled")
private val POLL_INTERVAL = appSettingKey<Duration>("continuarr.test.poll-interval")
private val BASE_URL = appSettingKey<URI>("continuarr.test.base-url")
private val DISPLAY_NAME = appSettingKey<String>("continuarr.test.display-name")

private class MapRepository(private val values: Map<String, String>) : AppSettingRepository {

	override fun findByConfigKey(configKey: String): AppSettingRow? = values[configKey]?.let { AppSettingRow(configKey, it) }

	override fun save(row: AppSettingRow): AppSettingRow = error("AppSettings never writes")
}

private fun settingsWith(vararg values: Pair<AppSettingKey<*>, String>) =
	AppSettings(MapRepository(values.associate { (key, value) -> key.name to value }))

class AppSettingsTest {

	@Test
	fun `get converts the stored string to the type the key declares`() {
		val settings = settingsWith(
			PAGE_SIZE to PAGE_SIZE_VALUE.toString(),
			FEATURE_ENABLED to "true",
			POLL_INTERVAL to "PT${POLL_MINUTES}M",
			BASE_URL to "https://plex.tv",
			DISPLAY_NAME to "Continuarr",
		)

		assertEquals(PAGE_SIZE_VALUE, settings.get(PAGE_SIZE))
		assertEquals(true, settings.get(FEATURE_ENABLED))
		assertEquals(Duration.ofMinutes(POLL_MINUTES), settings.get(POLL_INTERVAL))
		assertEquals(URI("https://plex.tv"), settings.get(BASE_URL))
		assertEquals("Continuarr", settings.get(DISPLAY_NAME))
	}

	@Test
	fun `a missing row throws naming the key`() {
		val error = assertFailsWith<IllegalStateException> { settingsWith().get(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE.name)
	}

	@Test
	fun `a value that doesn't convert throws naming the key`() {
		for ((key, value) in listOf(PAGE_SIZE to "abc", FEATURE_ENABLED to "ture", POLL_INTERVAL to "five", BASE_URL to "not a url")) {
			val error = assertFailsWith<IllegalStateException>(key.name) { settingsWith(key to value).get(key) }
			assertContains(error.message.orEmpty(), key.name)
		}
	}

	@Test
	fun `an empty value throws naming the key`() {
		val error = assertFailsWith<IllegalStateException> { settingsWith(PAGE_SIZE to "").get(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE.name)
	}
}
