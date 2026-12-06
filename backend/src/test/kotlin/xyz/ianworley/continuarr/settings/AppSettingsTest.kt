package xyz.ianworley.continuarr.settings

import xyz.ianworley.continuarr.settings.store.AppSettingRepository
import xyz.ianworley.continuarr.settings.store.AppSettingRow
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

private const val PAGE_SIZE_VALUE = 25

private val PAGE_SIZE = intKey("continuarr.test.page-size")
private val FEATURE_ENABLED = booleanKey("continuarr.test.feature-enabled")

private class MapRepository(private val values: Map<String, String>) : AppSettingRepository {

	override fun findByConfigKey(configKey: String): AppSettingRow? = values[configKey]?.let { AppSettingRow(configKey, it) }

	override fun save(row: AppSettingRow): AppSettingRow = error("AppSettings never writes")
}

class AppSettingsTest {

	@Test
	fun `get returns the type the key declares`() {
		val settings = AppSettings(MapRepository(mapOf(PAGE_SIZE.name to PAGE_SIZE_VALUE.toString(), FEATURE_ENABLED.name to "true")))

		assertEquals(PAGE_SIZE_VALUE, settings.get(PAGE_SIZE))
		assertEquals(true, settings.get(FEATURE_ENABLED))
	}

	@Test
	fun `a missing row throws naming the key`() {
		val error = assertFailsWith<IllegalStateException> { AppSettings(MapRepository(emptyMap())).get(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE.name)
	}

	@Test
	fun `a value the key rejects throws naming the key, with the parse failure as the cause`() {
		val settings = AppSettings(MapRepository(mapOf(PAGE_SIZE.name to "abc")))

		val error = assertFailsWith<IllegalStateException> { settings.get(PAGE_SIZE) }

		assertContains(error.message.orEmpty(), PAGE_SIZE.name)
		assertIs<NumberFormatException>(error.cause)
	}
}
