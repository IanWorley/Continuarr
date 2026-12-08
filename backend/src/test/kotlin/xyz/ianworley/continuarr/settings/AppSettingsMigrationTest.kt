package xyz.ianworley.continuarr.settings

import liquibase.integration.spring.SpringLiquibase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import xyz.ianworley.continuarr.TestcontainersConfiguration
import java.net.URI
import java.util.UUID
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
		jdbcClient.sql("UPDATE app_settings SET config_value = :value WHERE config_key = :key")
			.param("value", value)
			.param("key", AppSettingKeys.PLEX_TV_BASE_URL)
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
	fun `the migration seeds exactly the keys in AppSettingKeys`() {
		assertEquals(appSettingKeyNames().toSet(), configKeys())
	}

	@Test
	fun `every key reads as a non-blank String`() {
		val blank = appSettingKeyNames().filter { appSettings.get<String>(it).isBlank() }

		assertEquals(emptyList(), blank)
	}

	@Test
	fun `the Plex identity keys hold their defaults and a generated client ID`() {
		val identity = mapOf(
			AppSettingKeys.PLEX_PRODUCT to "Continuarr",
			AppSettingKeys.PLEX_VERSION to "0.0.1-SNAPSHOT",
			AppSettingKeys.PLEX_PLATFORM to "Linux",
			AppSettingKeys.PLEX_DEVICE to "Docker",
			AppSettingKeys.PLEX_DEVICE_NAME to "Continuarr",
		)

		assertEquals(identity, identity.mapValues { (key, _) -> appSettings.get<String>(key) })
		val clientId = appSettings.get<String>(AppSettingKeys.PLEX_CLIENT_ID)
		assertEquals(clientId, UUID.fromString(clientId).toString())
	}

	@Test
	fun `get reads the seeded base URL, and an UPDATE takes effect without a restart`() {
		assertEquals(URI(SEEDED_BASE_URL), appSettings.get<URI>(AppSettingKeys.PLEX_TV_BASE_URL))

		setBaseUrl(EMULATOR_BASE_URL)

		assertEquals(URI(EMULATOR_BASE_URL), appSettings.get<URI>(AppSettingKeys.PLEX_TV_BASE_URL))
	}

	@Test
	fun `a second migration run changes nothing and keeps an updated value and the client ID`() {
		setBaseUrl(EMULATOR_BASE_URL)
		val changesets = changesetCount()
		val clientId = appSettings.get<String>(AppSettingKeys.PLEX_CLIENT_ID)

		liquibase.afterPropertiesSet()

		assertEquals(changesets, changesetCount())
		assertEquals(URI(EMULATOR_BASE_URL), appSettings.get<URI>(AppSettingKeys.PLEX_TV_BASE_URL))
		assertEquals(clientId, appSettings.get<String>(AppSettingKeys.PLEX_CLIENT_ID))
	}
}
