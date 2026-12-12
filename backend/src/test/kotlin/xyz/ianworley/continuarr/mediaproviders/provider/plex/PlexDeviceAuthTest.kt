package xyz.ianworley.continuarr.mediaproviders.provider.plex

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import com.github.tomakehurst.wiremock.junit5.WireMockExtension
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.extension.RegisterExtension
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import xyz.ianworley.continuarr.TestcontainersConfiguration
import xyz.ianworley.continuarr.mediaproviders.service.PlexConnectionSettings
import xyz.ianworley.continuarr.settings.AppSettingKeys
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FRESH_DAYS = 2L
private const val NONCE = "/api/v2/auth/nonce"
private const val TOKEN = "/api/v2/auth/token"
private const val ACCOUNT = "storedAccountToken"
private const val SERVER = "storedServerToken"

@SpringBootTest
@Import(TestcontainersConfiguration::class)
@Transactional
class PlexDeviceAuthTest(
	@Autowired private val jdbc: JdbcClient,
	@Autowired private val entityManager: EntityManager,
	@Autowired private val client: PlexTvClient,
	@Autowired private val auth: PlexDeviceAuth,
	@Autowired private val keys: PlexDeviceKeyStore,
	@Autowired private val connections: PlexConnectionStore,
	@Autowired private val settings: PlexConnectionSettings,
) {
	@RegisterExtension
	private val tv = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build()

	private fun setBaseUrl(url: String) {
		jdbc.sql("UPDATE app_settings SET config_value = ? WHERE config_key = ?")
			.params(url, AppSettingKeys.PLEX_TV_BASE_URL).update()
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	fun `the next request uses the updated base URL row without rebuilding the client`() {
		tv.stubFor(get("/first$NONCE").willReturn(aResponse().withBody("""{"nonce":"one"}""")))
		tv.stubFor(get("/second$NONCE").willReturn(aResponse().withBody("""{"nonce":"two"}""")))

		val original = jdbc.sql("SELECT config_value FROM app_settings WHERE config_key = ?")
			.param(AppSettingKeys.PLEX_TV_BASE_URL).query(String::class.java).single()
		try {
			setBaseUrl("${tv.baseUrl()}/first")
			assertEquals("one", client.nonce())
			setBaseUrl("${tv.baseUrl()}/second")
			assertEquals("two", client.nonce())
		} finally {
			setBaseUrl(original)
		}
	}

	@Test
	fun `a fresh token fetches resources without a refresh`() {
		setBaseUrl(tv.baseUrl())
		keys.saveJwt(PlexTvJwt(assertNotNull(PlexToken.parseOrNull(ACCOUNT)), Instant.now(Clock.systemUTC()) + Duration.ofDays(FRESH_DAYS)))
		tv.stubFor(
			get(urlPathEqualTo("/api/v2/resources"))
				.withHeader("X-Plex-Token", equalTo(ACCOUNT))
				.willReturn(aResponse().withBody("[]")),
		)

		assertEquals(emptyList(), auth.resources())
		assertEquals(1, tv.allServeEvents.size)
	}

	@Test
	fun `a failed refresh keeps the JWT and expiry for the next use`() {
		val expiry = Instant.now(Clock.systemUTC()).truncatedTo(ChronoUnit.SECONDS) + Duration.ofHours(1)
		keys.saveJwt(PlexTvJwt(assertNotNull(PlexToken.parseOrNull(ACCOUNT)), expiry))
		refuseRefresh(HttpStatus.SERVICE_UNAVAILABLE)

		val retained = assertNotNull(keys.jwt())
		assertEquals(expiry, retained.expiresAt)
		assertTrue(retained.token.plaintext() == ACCOUNT)
	}

	@Test
	fun `a rejected signature clears the JWT and keeps the server connection`() {
		connections.link(URI(tv.baseUrl()), assertNotNull(PlexToken.parseOrNull(SERVER)))
		keys.saveJwt(PlexTvJwt(assertNotNull(PlexToken.parseOrNull(ACCOUNT)), Instant.now(Clock.systemUTC())))
		refuseRefresh(HttpStatus.UNPROCESSABLE_CONTENT)

		entityManager.flush()
		entityManager.clear()
		assertJwtCleared()
		assertTrue(connections.find()?.token == SERVER)
	}

	@Test
	fun `a 422 from resources clears a cached JWT even when no refresh was due`() {
		setBaseUrl(tv.baseUrl())
		keys.saveJwt(PlexTvJwt(assertNotNull(PlexToken.parseOrNull(ACCOUNT)), Instant.now(Clock.systemUTC()) + Duration.ofDays(FRESH_DAYS)))
		tv.stubFor(get(urlPathEqualTo("/api/v2/resources")).willReturn(aResponse().withStatus(HttpStatus.UNPROCESSABLE_CONTENT.value())))

		assertFailsWith<PlexTvException.UnexpectedResponse> { auth.resources() }

		assertJwtCleared()
	}

	@Test
	fun `unlink clears both JWT columns and keeps the device key`() {
		val jwk = keys.publicJwk()
		keys.saveJwt(PlexTvJwt(assertNotNull(PlexToken.parseOrNull(ACCOUNT)), Instant.now(Clock.systemUTC())))

		settings.unlink()

		assertJwtCleared()
		assertEquals(jwk, keys.publicJwk())
	}

	private fun refuseRefresh(status: HttpStatus) {
		setBaseUrl(tv.baseUrl())
		tv.stubFor(get(NONCE).willReturn(aResponse().withBody("""{"nonce":"challenge"}""")))
		tv.stubFor(post(TOKEN).willReturn(aResponse().withStatus(status.value())))

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { auth.resources() }
		assertEquals(status.value(), failure.status)
	}

	private fun assertJwtCleared() {
		assertNull(keys.jwt())
		assertTrue(jdbc.sql("SELECT plex_tv_jwt IS NULL AND plex_tv_jwt_expires_at IS NULL FROM plex_device_key").query(Boolean::class.java).single())
	}
}
