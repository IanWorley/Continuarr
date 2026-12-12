package xyz.ianworley.continuarr.mediaproviders.provider.plex

import com.github.tomakehurst.wiremock.client.MappingBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import com.github.tomakehurst.wiremock.junit5.WireMockExtension
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder
import org.junit.jupiter.api.extension.RegisterExtension
import org.springframework.http.HttpStatus
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import java.io.PrintWriter
import java.io.StringWriter
import java.net.ServerSocket
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val CLIENT_ID = "3f2b8c1e-test-client-id"
private const val SERVER_TOKEN = "serverTokenXyz789"
private const val ACCOUNT_TOKEN = "accountTokenQrs456"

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

private class MapAppSettings(val values: MutableMap<String, String>) : AppSettings {
	override fun <T : Any> get(key: String, type: Class<T>): T = type.cast(checkNotNull(values[key]) { "No app_settings row for $key" })
}

private fun traceOf(failure: Throwable): String = StringWriter().also { failure.printStackTrace(PrintWriter(it)) }.toString()

class PlexTvClientTest {

	@RegisterExtension
	private val wireMock: WireMockExtension = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build()

	private val settings = MapAppSettings((IDENTITY + (AppSettingKeys.PLEX_TV_BASE_URL to "")).toMutableMap())
	private fun client(baseUrl: String = wireMock.baseUrl()): PlexTvClient {
		settings.values[AppSettingKeys.PLEX_TV_BASE_URL] = baseUrl
		return PlexTvClient(settings)
	}

	private fun stub(mapping: MappingBuilder, status: HttpStatus = HttpStatus.OK, body: String = "") {
		wireMock.stubFor(mapping.willReturn(aResponse().withStatus(status.value()).withHeader("Content-Type", "application/json").withBody(body)))
	}

	private fun RequestPatternBuilder.withIdentity(): RequestPatternBuilder = apply {
		IDENTITY_HEADERS.forEach { (name, value) -> withHeader(name, equalTo(value)) }
		withHeader("Accept", equalTo("application/json"))
	}

	@Test
	fun `the nonce request sends the identity headers`() {
		stub(get(urlPathEqualTo("/api/v2/auth/nonce")), body = """{"nonce":"challenge"}""")

		assertEquals("challenge", client().nonce())
		wireMock.verify(getRequestedFor(urlPathEqualTo("/api/v2/auth/nonce")).withIdentity())
	}

	@Test
	fun `a malformed token response never quotes the JWT or request body`() {
		stub(post(urlPathEqualTo("/api/v2/auth/token")), body = """{"auth_token":"header.$ACCOUNT_TOKEN.signature"}""")

		val failure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().token("signedChallenge") }

		assertFalse(ACCOUNT_TOKEN in traceOf(failure))
		assertFalse("signedChallenge" in traceOf(failure))
		wireMock.verify(postRequestedFor(urlPathEqualTo("/api/v2/auth/token")).withIdentity())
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
		stub(get(urlPathEqualTo("/api/v2/auth/nonce")), body = """{"nonce":"challenge"}""")
		val client = client()
		client.nonce()

		settings.values[AppSettingKeys.PLEX_DEVICE_NAME] = "Renamed"
		client.nonce()

		wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/v2/auth/nonce")).withHeader("X-Plex-Device-Name", equalTo("Continuarr")))
		wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/v2/auth/nonce")).withHeader("X-Plex-Device-Name", equalTo("Renamed")))
	}

	@Test
	fun `a schemeless or non-http base URL fails naming the key, before any request`() {
		listOf("plex.tv", "ftp://plex.tv", "https://user@plex.tv").forEach { baseUrl ->
			val failure = assertFailsWith<IllegalStateException> { client(baseUrl).nonce() }

			assertContains(failure.message.orEmpty(), AppSettingKeys.PLEX_TV_BASE_URL)
		}
		assertEquals(0, wireMock.allServeEvents.size)
	}

	@Test
	fun `an identity value that can't be a header fails naming the key, before any request`() {
		listOf("Ian\u2019s NAS", "Continuarr\r\nX-Injected: 1").forEach { deviceName ->
			settings.values[AppSettingKeys.PLEX_DEVICE_NAME] = deviceName

			val failure = assertFailsWith<IllegalStateException> { client().nonce() }

			assertContains(failure.message.orEmpty(), AppSettingKeys.PLEX_DEVICE_NAME)
		}
		assertEquals(0, wireMock.allServeEvents.size)
	}

	@Test
	fun `a closed port is unreachable, and the failure never shows the device JWT`() {
		val closedPort = ServerSocket(0).use { it.localPort }

		val failure = assertFailsWith<PlexTvException.Unreachable> { client("http://127.0.0.1:$closedPort").token("signedChallenge") }

		assertContains(failure.message.orEmpty(), "POST /api/v2/auth/token")
		val trace = traceOf(failure)
		assertFalse("signedChallenge" in trace)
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
		stub(get(urlPathEqualTo("/api/v2/resources")), body = RESOURCES_BODY.replace(""""accessToken":"$SERVER_TOKEN",""", ""))

		val serverFailure = assertFailsWith<PlexTvException.UnexpectedResponse> { client().resources(token(ACCOUNT_TOKEN)) }

		assertContains(serverFailure.message.orEmpty(), "accessToken")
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
}
