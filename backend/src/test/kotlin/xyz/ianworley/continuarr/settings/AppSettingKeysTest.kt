package xyz.ianworley.continuarr.settings

import java.io.File
import kotlin.reflect.full.memberProperties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val MAIN_SOURCES = "src/main/kotlin"
private const val KEYS_FILE = "AppSettingKeys.kt"

/** Every AppSettingKey constant in AppSettingKeys, read by reflection so a new key needs no second list. */
fun appSettingKeys(): List<AppSettingKey<*>> =
	AppSettingKeys::class.memberProperties.mapNotNull { it.get(AppSettingKeys) as? AppSettingKey<*> }

class AppSettingKeysTest {

	@Test
	fun `no main source outside AppSettingKeys holds a key name`() {
		val names = appSettingKeys().map { it.name }
		val sources = File(MAIN_SOURCES).walk().filter { it.isFile && it.extension == "kt" }.toList()
		assertTrue(sources.any { it.name == KEYS_FILE }, "Gradle runs tests from backend/, so $MAIN_SOURCES must resolve")

		val offenders = sources
			.filter { it.name != KEYS_FILE }
			.flatMap { file -> names.filter { "\"$it\"" in file.readText() }.map { "${file.path}: $it" } }

		assertEquals(emptyList(), offenders)
	}
}
