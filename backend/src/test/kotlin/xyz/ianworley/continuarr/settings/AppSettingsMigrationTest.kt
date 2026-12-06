package xyz.ianworley.continuarr.settings

import liquibase.integration.spring.SpringLiquibase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import xyz.ianworley.continuarr.TestcontainersConfiguration
import java.net.URI
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEEDED_BASE_URL = "https://plex.tv"
private const val EMULATOR_BASE_URL = "http://localhost:32400"

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class AppSettingsMigrationTest(
	@Autowired private val appSettings: AppSettings,
	@Autowired private val jdbcClient: JdbcClient,
	@Autowired private val liquibase: SpringLiquibase,
) {

	private fun setBaseUrl(value: String) {
		// The emulator override from #253, written as an admin would run it.
		jdbcClient.sql("UPDATE app_settings SET config_value = :value WHERE config_key = :key")
			.param("value", value)
			.param("key", AppSettingKeys.PLEX_TV_BASE_URL.name)
			.update()
	}

	private fun configKeys(): Set<String?> =
		jdbcClient.sql("SELECT config_key FROM app_settings").query(String::class.java).set()

	private fun changesetCount(): Long =
		jdbcClient.sql("SELECT count(*) FROM databasechangelog").query(Long::class.java).single()

	@AfterTest
	fun restoreSeed() {
		setBaseUrl(SEEDED_BASE_URL)
	}

	@Test
	fun `the migration seeds exactly the keys in AppSettingKeys, and each one reads`() {
		val keys = appSettingKeys()

		assertEquals(keys.map { it.name }.toSet(), configKeys())
		keys.forEach { appSettings.get(it) }
	}

	@Test
	fun `get reads the seeded base URL, and an UPDATE takes effect without a restart`() {
		assertEquals(URI(SEEDED_BASE_URL), appSettings.get(AppSettingKeys.PLEX_TV_BASE_URL))

		setBaseUrl(EMULATOR_BASE_URL)

		assertEquals(URI(EMULATOR_BASE_URL), appSettings.get(AppSettingKeys.PLEX_TV_BASE_URL))
	}

	@Test
	fun `a second migration run changes nothing and keeps an updated value`() {
		setBaseUrl(EMULATOR_BASE_URL)
		val changesets = changesetCount()

		liquibase.afterPropertiesSet()

		assertEquals(changesets, changesetCount())
		assertEquals(URI(EMULATOR_BASE_URL), appSettings.get(AppSettingKeys.PLEX_TV_BASE_URL))
	}
}
