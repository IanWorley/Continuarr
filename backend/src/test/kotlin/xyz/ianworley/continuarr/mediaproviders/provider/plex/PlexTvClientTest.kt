package xyz.ianworley.continuarr.mediaproviders.provider.plex

import com.github.tomakehurst.wiremock.client.MappingBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import com.github.tomakehurst.wiremock.junit5.WireMockExtension
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder
import org.junit.jupiter.api.extension.RegisterExtension
import org.springframework.http.HttpStatus
import tools.jackson.databind.json.JsonMapper
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import java.io.PrintWriter
import java.io.StringWriter
import java.net.ServerSocket
import java.net.URI
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CLIENT_ID = "3f2b8c1e-test-client-id"
private const val PIN_TOKEN = "pinTokenAbc123"
private const val SERVER_TOKEN = "serverTokenXyz789"
private const val ACCOUNT_TOKEN = "accountTokenQrs456"
private const val PIN_ID = 1000000L
private const val PIN_CODE = "000000000000000000000lfls"
private const val EXPIRES_AT = "2026-12-06T06:42:18.252786686Z"
private const val DEVICE_JWT_LIFETIME_SECONDS = 300L
private const val NOW = "2026-12-06T06:12:18Z"

private val IDENTITY = mapOf(
	AppSettingKeys.PLEX_CLIENT_ID to CLIENT_ID,
	AppSettingKeys.PLEX_PRODUCT to "Continuarr",
	AppSettingKeys.PLEX_VERSION to "0.0.1-SNAPSHOT",
	AppSettingKeys.PLEX_PLATFORM to "Linux",
	AppSettingKeys.PLEX_DEVICE to "Docker",
	AppSettingKeys.PLEX_DEVICE_NAME to "Continuarr",
)
private val IDENTITY_HEADERS = mapOf(
	"X-Plex-Client-Identifier" to CLIENT_ID,
	"X-Plex-Product" to "Continuarr",
	"X-Plex-Version" to "0.0.1-SNAPSHOT",
	"X-Plex-Platform" to "Linux",
	"X-Plex-Device" to "Docker",
	"X-Plex-Device-Name" to "Continuarr",
)

private fun pinBody(authToken: String?) =
	"""{"id":$PIN_ID,"code":"$PIN_CODE","product":"Continuarr","trusted":false,"clientIdentifier":"$CLIENT_ID","expiresIn":1800,""" +
		""""createdAt":"2026-12-06T06:12:18.252786686Z","expiresAt":"$EXPIRES_AT","authToken":${authToken?.let { "\"$it\"" } ?: "null"},""" +
		""""newRegistration":null,"location":{"code":"US"}}"""

// Trimmed from plex-mock 7f6cb85's answer: one server and one player.
private val RESOURCES_BODY = """[
	{"name":"plex-mock","product":"Plex Media Server","clientIdentifier":"00000000-mock-0000-0000-000000000000","provides":"server",
	 "accessToken":"$SERVER_TOKEN","owned":true,"home":false,"relay":false,"presence":true,"connections":[
	  {"protocol":"http","address":"localhost","port":32498,"uri":"http://localhost:32498","local":true,"relay":false,"IPv6":false},
	  {"protocol":"https","address":"relay.plex.direct","port":8443,"uri":"https://relay.plex.direct:8443","local":false,"relay":true,"IPv6":false}]},
	{"name":"plex-mock web player","product":"Plex Web","clientIdentifier":"00000000-mock-0000-0000-00000000web0","provides":"client,player",
	 "accessToken":"playerTokenNop000","owned":true,"connections":[
	  {"protocol":"https","address":"localhost","port":32500,"uri":"https://localhost:32500","local":true,"relay":false,"IPv6":false}]}
]"""

/** The key store over an in-memory row, so the real signing path runs without Postgres. */
private class InMemoryDeviceKeys : PlexDeviceKeyRepository {
	val key = generatePlexDeviceKey()

	override fun publicJwk(): String = key.publicJwk

	override fun privateKey(): String = key.privateKeyPkcs8

	override fun insertIfMissing(privateKey: String, publicJwk: String): Int = 0
}

private class MapAppSettings(val values: MutableMap<String, String>) : AppSettings {
	override fun <T : Any> get(key: String, type: Class<T>): T = type.cast(checkNotNull(values[key]) { "No app_settings row for $key" })
}

private fun traceOf(failure: Throwable): String = StringWriter().also { failure.printStackTrace(PrintWriter(it)) }.toString()

class PlexTvClientTest {

	@RegisterExtension
	private val wireMock: WireMockExtension = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build()

	private val json = JsonMapper.builder().build()
	private val keys = InMemoryDeviceKeys()
	private val settings = MapAppSettings((IDENTITY + (AppSettingKeys.PLEX_TV_BASE_URL to "")).toMutableMap())
	private val now = Instant.parse(NOW)

	private fun client(baseUrl: String = wireMock.baseUrl()): PlexTvClient {
		settings.values[AppSettingKeys.PLEX_TV_BASE_URL] = baseUrl
		return PlexTvClient(settings, PlexDeviceKeyStore(keys), Clock.fixed(now, ZoneOffset.UTC))
	}

	private fun stub(mapping: MappingBuilder, status: HttpStatus = HttpStatus.OK, body: String = "") {
		wireMock.stubFor(mapping.willReturn(aResponse().withStatus(status.value()).withHeader("Content-Type", "application/json").withBody(body)))
	}

	private fun RequestPatternBuilder.withIdentity(): RequestPatternBuilder = apply {
		IDENTITY_HEADERS.forEach { (name, value) -> withHeader(name, equalTo(value)) }
		withHeader("Accept", equalTo("application/json"))
	}

	@Test
	fun `createPin posts a strong PIN carrying the stored public JWK and the identity headers`() {
		stub(post(urlPathEqualTo("/api/v2/pins")), HttpStatus.CREATED, pinBody(null))

		val pin = client().createPin()

		assertEquals(PlexPin(PIN_ID, PIN_CODE, Instant.parse(EXPIRES_AT), null), pin)
		val kid = json.readTree(keys.key.publicJwk).get("kid").stringValue()
		wireMock.verify(
			postRequestedFor(urlPathEqualTo("/api/v2/pins"))
				.withQueryParam("strong", equalTo("true"))
				.withIdentity()
				.withHeader("Content-Type", equalTo("application/json"))
				.withRequestBody(matchingJsonPath("$.jwk.kid", equalTo(kid)))
				.withRequestBody(matchingJsonPath("$.jwk.kty", equalTo("OKP"))),
		)
	}

	@Test
	fun `pollPin sends a device JWT that the stored public key verifies, and returns the authToken`() {
		stub(get(urlPathEqualTo("/api/v2/pins/$PIN_ID")), body = pinBody(PIN_TOKEN))

		val pin = client().pollPin(PIN_ID)

		assertEquals(PIN_TOKEN, pin.authToken?.plaintext())
		val request = wireMock.findAll(getRequestedFor(urlPathEqualTo("/api/v2/pins/$PIN_ID")).withIdentity()).single()
		val (header, claims, signature) = request.queryParameter("deviceJWT").firstValue().split('.')
		val jwk = json.readTree(keys.key.publicJwk)
		assertEquals(mapOf("alg" to "EdDSA", "kid" to jwk.get("kid").stringValue(), "typ" to "JWT"), decode(header))
		assertEquals(
			mapOf("aud" to "plex.tv", "iss" to CLIENT_ID, "iat" to now.epochSecond.toString(), "exp" to (now.epochSecond + DEVICE_JWT_LIFETIME_SECONDS).toString()),
			decode(claims),
		)
		val publicKey = KeyFactory.getInstance("Ed25519").generatePublic(
			X509EncodedKeySpec(HexFormat.of().parseHex("302a300506032b6570032100") + Base64.getUrlDecoder().decode(jwk.get("x").stringValue())),
		)
		val verified = Signature.getInstance("Ed25519").run {
			initVerify(publicKey)
			update("$header.$claims".toByteArray(Charsets.US_ASCII))
			verify(Base64.getUrlDecoder().decode(signature))
		}
		assertTrue(verified)
	}

	@Test
	fun `pollPin returns a null authToken while the PIN waits for approval`() {
		stub(get(urlPathEqualTo("/api/v2/pins/$PIN_ID")), body = pinBody(null))

		assertNull(client().pollPin(PIN_ID).authToken)
	}

	@Test
	fun `resources sends the account token and keeps only servers with their connections`() {
		stub(get(urlPathEqualTo("/api/v2/resources")), body = RESOURCES_BODY)

		val servers = client().resources(token(ACCOUNT_TOKEN))

		assertEquals(listOf("00000000-mock-0000-0000-000000000000"), servers.map { it.id })
		val server = servers.single()
		assertEquals(listOf("plex-mock", true, SERVER_TOKEN), listOf(server.name, server.owned, server.accessToken.plaintext()))
		assertEquals(
			listOf(
				PlexServerConnection(URI("http://localhost:32498"), local = true, relay = false),
				PlexServerConnection(URI("https://relay.plex.direct:8443"), local = false, relay = true),
			),
			server.connections,
		)
		wireMock.verify(
			getRequestedFor(urlPathEqualTo("/api/v2/resources"))
				.withQueryParam("includeHttps", equalTo("1"))
				.withQueryParam("includeRelay", equalTo("1"))
				.withQueryParam("includeIPv6", equalTo("1"))
				.withHeader("X-Plex-Token", equalTo(ACCOUNT_TOKEN))
				.withIdentity(),
		)
	}

	@Test
	fun `every call reads the identity from app_settings again`() {
		stub(post(urlPathEqualTo("/api/v2/pins")), HttpStatus.CREATED, pinBody(null))
		val client = client()
		client.createPin()

		settings.values[AppSettingKeys.PLEX_DEVICE_NAME] = "Renamed"
		client.createPin()

		wireMock.verify(1, postRequestedFor(urlPathEqualTo("/api/v2/pins")).withHeader("X-Plex-Device-Name", equalTo("Continuarr")))
		wireMock.verify(1, postRequestedFor(urlPathEqualTo("/api/v2/pins")).withHeader("X-Plex-Device-Name", equalTo("Renamed")))
	}

	@Test
	fun `a schemeless or non-http base URL fails naming the key, before any request`() {
		listOf("plex.tv", "ftp://plex.tv", "https://user@plex.tv").forEach { baseUrl ->
			val failure = assertFailsWith<IllegalStateException> { client(baseUrl).createPin() }

			assertContains(failure.message.orEmpty(), AppSettingKeys.PLEX_TV_BASE_URL)
		}
		assertEquals(0, wireMock.allServeEvents.size)
	}

	@Test
	fun `an identity value that can't be a header fails naming the key, before any request`() {
		listOf("Ian\u2019s NAS", "Continuarr\r\nX-Injected: 1").forEach { deviceName ->
			settings.values[AppSettingKeys.PLEX_DEVICE_NAME] = deviceName

			val failure = assertFailsWith<IllegalStateException> { client().createPin() }

			assertContains(failure.message.orEmpty(), AppSettingKeys.PLEX_DEVICE_NAME)
		}
		assertEquals(0, wireMock.allServeEvents.size)
	}

	@Test
	fun `a closed port is unreachable, and the failure never shows the device JWT`() {
		val closedPort = ServerSocket(0).use { it.localPort }

		val failure = assertFailsWith<PlexTvException.Unreachable> { client("http://127.0.0.1:$closedPort").pollPin(PIN_ID) }

		assertContains(failure.message.orEmpty(), "GET /api/v2/pins/$PIN_ID")
		val trace = traceOf(failure)
		assertFalse("deviceJWT" in trace, trace)
		assertFalse("eyJ" in trace, trace)
	}

	@Test
	fun `a body that isn't JSON is unexpected, and the failure never quotes it`() {
		// Jackson quotes the token it can't read, here the unquoted access token.
		stub(get(urlPathEqualTo("/api/v2/resources")), body = """[{"name":"plex-mock","accessToken":$SERVER_TOKEN}]""")

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().resources(token(ACCOUNT_TOKEN)) }

		assertFalse(SERVER_TOKEN in traceOf(failure))
		assertFalse(ACCOUNT_TOKEN in traceOf(failure))
	}

	@Test
	fun `a missing field is unexpected`() {
		stub(get(urlPathEqualTo("/api/v2/pins/$PIN_ID")), body = pinBody(null).replace(""""code":"$PIN_CODE",""", ""))
		stub(get(urlPathEqualTo("/api/v2/resources")), body = RESOURCES_BODY.replace(""""accessToken":"$SERVER_TOKEN",""", ""))

		val pinFailure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().pollPin(PIN_ID) }
		val serverFailure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().resources(token(ACCOUNT_TOKEN)) }

		assertContains(pinFailure.message.orEmpty(), "code")
		assertContains(serverFailure.message.orEmpty(), "accessToken")
	}

	@Test
	fun `a PIN without an authToken field is unexpected, while an explicit null means pending`() {
		stub(get(urlPathEqualTo("/api/v2/pins/$PIN_ID")), body = pinBody(null).replace(""""authToken":null,""", ""))

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().pollPin(PIN_ID) }

		assertContains(failure.message.orEmpty(), "authToken")
	}

	@Test
	fun `an error status is unexpected and names the call, never the token`() {
		stub(get(urlPathEqualTo("/api/v2/resources")), HttpStatus.UNAUTHORIZED, """{"errors":[{"code":1001,"message":"User could not be authenticated"}]}""")

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().resources(token(ACCOUNT_TOKEN)) }

		assertEquals("plex.tv answered GET /api/v2/resources with 401", failure.message)
		assertFalse(ACCOUNT_TOKEN in traceOf(failure))
	}

	@Test
	fun `a redirect is not followed, so the token never reaches its target`() {
		wireMock.stubFor(
			get(urlPathEqualTo("/api/v2/resources")).willReturn(aResponse().withStatus(HttpStatus.FOUND.value()).withHeader("Location", "${wireMock.baseUrl()}/elsewhere")),
		)
		stub(get(urlPathEqualTo("/elsewhere")), body = RESOURCES_BODY)

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().resources(token(ACCOUNT_TOKEN)) }

		assertEquals("plex.tv answered GET /api/v2/resources with 302", failure.message)
		wireMock.verify(0, getRequestedFor(urlPathEqualTo("/elsewhere")))
		assertEquals(1, wireMock.findAll(getRequestedFor(anyUrl())).size)
	}

	private fun token(raw: String) = checkNotNull(PlexToken.parseOrNull(raw))

	private fun decode(part: String): Map<String, String> =
		json.readTree(Base64.getUrlDecoder().decode(part)).properties().associate { (name, value) -> name to value.asString() }
}
