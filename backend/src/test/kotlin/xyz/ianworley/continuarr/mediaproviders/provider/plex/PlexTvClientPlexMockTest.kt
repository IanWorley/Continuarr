package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.client.RestClient
import org.testcontainers.containers.GenericContainer
import xyz.ianworley.continuarr.TestcontainersConfiguration
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import xyz.ianworley.continuarr.settings.get
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val MOCK_IMAGE = "plexmock-local:7f6cb85"
private const val MOCK_PORT = 32400
private const val MOCK_OWNER = "mock-account-token"
private const val JWT_DAYS = 7L

@SpringBootTest
@Import(TestcontainersConfiguration::class)
@Transactional
@EnabledIfEnvironmentVariable(named = "RUN_PLEX_MOCK", matches = "true")
class PlexTvClientPlexMockTest(
	@Autowired private val jdbc: JdbcClient,
	@Autowired private val settings: AppSettings,
	@Autowired private val keys: PlexDeviceKeyStore,
	@Autowired private val auth: PlexDeviceAuth,
) {
	@Test
	fun `a registered device can refresh its JWT and fetch servers again`() {
		// The first refresh consumes the mock owner's credential. Give each run its own server.
		GenericContainer<Nothing>(MOCK_IMAGE).use { mock ->
			mock.addExposedPort(MOCK_PORT)
			mock.start()
			jdbc.sql("UPDATE app_settings SET config_value = ? WHERE config_key = ?")
				.params("http://${mock.host}:${mock.firstMappedPort}", AppSettingKeys.PLEX_TV_BASE_URL).update()
			registerMockFixture()
			verifyRefresh()
		}
	}

	private fun verifyRefresh() {
		assertTrue(auth.resources().any { it.connections.isNotEmpty() })
		val first = assertNotNull(keys.jwt())
		keys.saveJwt(first.copy(expiresAt = Instant.now(Clock.systemUTC()) + Duration.ofHours(1)))

		assertTrue(auth.resources().any { it.connections.isNotEmpty() })
		val refreshed = assertNotNull(keys.jwt())
		assertTrue(first.token.plaintext() != refreshed.token.plaintext())
		assertTrue(Duration.between(Instant.now(Clock.systemUTC()), refreshed.expiresAt).minusDays(JWT_DAYS).abs() < Duration.ofMinutes(1))
	}

	// plex-mock 7f6cb85 requires its owner token for this fixture. This only tests refresh after registration.
	private fun registerMockFixture() {
		RestClient.create(settings.get<String>(AppSettingKeys.PLEX_TV_BASE_URL)).post().uri("/api/v2/auth/jwk")
			.header("X-Plex-Client-Identifier", settings.get<String>(AppSettingKeys.PLEX_CLIENT_ID))
			.header("X-Plex-Token", MOCK_OWNER)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.body("""{"jwk":${keys.publicJwk()}}""")
			.retrieve().toBodilessEntity()
	}
}
