package xyz.ianworley.continuarr.settings

import java.io.File
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val MAIN_SOURCES = "src/main/kotlin"
private const val KEYS_FILE = "AppSettingKeys.kt"

/** Every key name in AppSettingKeys, read by reflection so a new key needs no second list. */
fun appSettingKeyNames(): List<String> = AppSettingKeys::class.java.declaredFields
	.filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
	.map { it.get(null) as String }

class AppSettingKeysTest {

	@Test
	fun `no main source outside AppSettingKeys holds a key name`() {
		val names = appSettingKeyNames()
		val sources = File(MAIN_SOURCES).walk().filter { it.isFile && it.extension == "kt" }.toList()
		assertTrue(sources.any { it.name == KEYS_FILE }, "Gradle runs tests from backend/, so $MAIN_SOURCES must resolve")

		val offenders = sources
			.filter { it.name != KEYS_FILE }
			.flatMap { file -> names.filter { "\"$it\"" in file.readText() }.map { "${file.path}: $it" } }

		assertEquals(emptyList(), offenders)
	}
}
