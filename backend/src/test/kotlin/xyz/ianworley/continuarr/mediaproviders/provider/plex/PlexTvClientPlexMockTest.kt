package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.slf4j.LoggerFactory
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import java.time.Clock
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val PLEX_MOCK_URL = "PLEX_MOCK_URL"
private const val JWT_PARTS = 3

/**
 * The PIN flow against a running plex-mock, which approves a PIN on its first poll. CI can't build the private plex-mock
 * image, so this runs only where PLEX_MOCK_URL is set, such as `PLEX_MOCK_URL=http://localhost:32400`.
 */
@EnabledIfEnvironmentVariable(named = PLEX_MOCK_URL, matches = ".+")
class PlexTvClientPlexMockTest {

	private val log = LoggerFactory.getLogger(PlexTvClientPlexMockTest::class.java)

	private val settings = object : AppSettings {
		// A fresh client ID per run, so plex-mock never sees this key registered to another device.
		val values = mapOf(
			AppSettingKeys.PLEX_TV_BASE_URL to System.getenv(PLEX_MOCK_URL),
			AppSettingKeys.PLEX_CLIENT_ID to UUID.randomUUID().toString(),
			AppSettingKeys.PLEX_PRODUCT to "Continuarr",
			AppSettingKeys.PLEX_VERSION to "0.0.1-SNAPSHOT",
			AppSettingKeys.PLEX_PLATFORM to "Linux",
			AppSettingKeys.PLEX_DEVICE to "Docker",
			AppSettingKeys.PLEX_DEVICE_NAME to "Continuarr",
		)

		override fun <T : Any> get(key: String, type: Class<T>): T = type.cast(checkNotNull(values[key]))
	}

	private val key = generatePlexDeviceKey()
	private val deviceKeys = object : PlexDeviceKeyRepository {
		override fun publicJwk(): String = key.publicJwk

		override fun privateKey(): String = key.privateKeyPkcs8

		override fun insertIfMissing(privateKey: String, publicJwk: String): Int = 0
	}

	@Test
	fun `createPin, then pollPin with a device JWT, then resources with the plex tv JWT`() {
		val client = PlexTvClient(settings, PlexDeviceKeyStore(deviceKeys), Clock.systemUTC())

		val created = client.createPin()
		log.info("plex-mock created PIN {} with code {}, expiring {}", created.id, created.code, created.expiresAt)
		val polled = client.pollPin(created.id)
		val jwt = assertNotNull(polled.authToken, "plex-mock approves a PIN on its first poll")
		log.info("plex-mock answered the poll with a token of {} dot-separated parts", jwt.plaintext().split('.').size)
		val servers = client.resources(jwt)
		servers.forEach { server ->
			log.info("plex-mock server {} ({}), owned {}, connections {}", server.name, server.id, server.owned, server.connections)
		}

		assertEquals(created.id, polled.id)
		assertEquals(JWT_PARTS, jwt.plaintext().split('.').size, "a PIN made with a JWK and polled with a device JWT hands out a JWT")
		assertTrue(servers.isNotEmpty())
		assertTrue(servers.all { it.connections.isNotEmpty() })
	}
}
