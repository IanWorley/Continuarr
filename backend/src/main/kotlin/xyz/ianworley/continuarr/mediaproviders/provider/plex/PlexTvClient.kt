package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import xyz.ianworley.continuarr.mediaproviders.provider.jellyfin.parseBaseUrlOrNull
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import xyz.ianworley.continuarr.settings.get
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.util.Base64

private const val CONNECT_TIMEOUT_SECONDS = 5L
private const val READ_TIMEOUT_SECONDS = 30L
private val PLEX_TV_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS)
private val PLEX_TV_READ_TIMEOUT: Duration = Duration.ofSeconds(READ_TIMEOUT_SECONDS)

private const val NONCE_PATH = "/api/v2/auth/nonce"
private const val TOKEN_PATH = "/api/v2/auth/token"
private const val JWT_PARTS = 3
private const val RESOURCES_PATH = "/api/v2/resources"
private const val TOKEN_HEADER = "X-Plex-Token"
private const val SERVER = "server"

/** The X-Plex-* headers plex.tv identifies Continuarr by, each read from app_settings on every call. */
private val IDENTITY_HEADERS = listOf(
	"X-Plex-Client-Identifier" to AppSettingKeys.PLEX_CLIENT_ID,
	"X-Plex-Product" to AppSettingKeys.PLEX_PRODUCT,
	"X-Plex-Version" to AppSettingKeys.PLEX_VERSION,
	"X-Plex-Platform" to AppSettingKeys.PLEX_PLATFORM,
	"X-Plex-Device" to AppSettingKeys.PLEX_DEVICE,
	"X-Plex-Device-Name" to AppSettingKeys.PLEX_DEVICE_NAME,
)

private val JSON = JsonMapper.builder().build()

// The JDK client refuses any other header value before it sends the request.
private val HEADER_CHARACTERS = ' '..'~'

data class PlexTvJwt(val token: PlexToken, val expiresAt: Instant)

/** A server from plex.tv's resources. [id] is its clientIdentifier. [accessToken]'s toString hides it. */
data class PlexServer(val id: String, val name: String, val owned: Boolean, val accessToken: PlexToken, val connections: List<PlexServerConnection>)

data class PlexServerConnection(val uri: URI, val local: Boolean, val relay: Boolean)

/** No message holds a token, a device JWT, or a response body. */
sealed class PlexTvException(message: String, cause: Throwable? = null, val status: Int? = null) : RuntimeException(message, cause) {
	class Unreachable(message: String, cause: Throwable? = null) : PlexTvException(message, cause)

	class UnexpectedResponse(message: String, cause: Throwable? = null, status: Int? = null) : PlexTvException(message, cause, status)
}

/**
 * Stands in for a Jackson exception as a cause: it keeps the class names of [hidden]'s cause chain and its stack trace,
 * and drops the messages, because Jackson quotes the token it couldn't read, which can be an access token.
 */
private class Redacted(hidden: Throwable) :
	RuntimeException(generateSequence(hidden) { it.cause }.joinToString(" <- ") { it.javaClass.name } + " (messages hidden)") {
	init {
		stackTrace = hidden.stackTrace
	}
}

/** Reads the base URL and all six identity headers from app_settings on each request. */
class PlexTvClient(
	private val appSettings: AppSettings,
	readTimeout: Duration = PLEX_TV_READ_TIMEOUT,
) {

	private val requestFactory = JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(PLEX_TV_CONNECT_TIMEOUT).build())
		.apply { setReadTimeout(readTimeout) }

	fun nonce(): String = send(HttpMethod.GET, NONCE_PATH) { it.text("nonce").ifBlank { unexpected("an empty nonce") } }

	fun token(deviceJwt: String): PlexTvJwt =
		send(HttpMethod.POST, TOKEN_PATH, body = JSON.writeValueAsString(mapOf("jwt" to deviceJwt))) { it.toJwt() }

	/** The account's servers, the resources whose `provides` includes `server`, fetched with the account [token]. */
	fun resources(token: PlexToken): List<PlexServer> = send(
		HttpMethod.GET,
		RESOURCES_PATH,
		token = token,
		query = "?includeHttps=1&includeRelay=1&includeIPv6=1",
	) { body -> body.elements(RESOURCES_PATH).filter { it.provides(SERVER) }.map { it.toServer() } }

	private fun headerValue(key: String): String = appSettings.get<String>(key).takeIf { value -> value.all { it in HEADER_CHARACTERS } }
		?: throw IllegalStateException("The app_settings value for $key isn't printable ASCII, so it can't be an HTTP header")

	private fun baseUrl(): URI {
		val raw = appSettings.get<String>(AppSettingKeys.PLEX_TV_BASE_URL)
		return parseBaseUrlOrNull(raw)
			?: throw IllegalStateException("The app_settings value for ${AppSettingKeys.PLEX_TV_BASE_URL} isn't an http or https base URL")
	}

	private fun <T> send(
		method: HttpMethod,
		path: String,
		body: String? = null,
		token: PlexToken? = null,
		query: String = "",
		parse: Parsed.(JsonNode) -> T,
	): T {
		val call = "$method $path"
		val request = restClient().method(method).uri(path + query)
		token?.let { request.header(TOKEN_HEADER, it.plaintext()) }
		body?.let { request.contentType(MediaType.APPLICATION_JSON).body(it) }
		return try {
			request.exchange { _, response ->
				val status = response.statusCode
				if (!status.is2xxSuccessful) throw PlexTvException.UnexpectedResponse("plex.tv answered $call with ${status.value()}", status = status.value())
				val bytes = try {
					response.body.readAllBytes()
				} catch (e: IOException) {
					throw PlexTvException.Unreachable("Lost plex.tv while reading $call", e)
				}
				val json = try {
					JSON.readTree(bytes)
				} catch (e: JacksonException) {
					throw PlexTvException.UnexpectedResponse("plex.tv answered $call with a body that isn't JSON", Redacted(e))
				}
				Parsed(call).parse(json)
			}
		} catch (e: ResourceAccessException) {
			throw PlexTvException.Unreachable("Can't reach plex.tv for $call", e)
		}
	}

	// The JDK client never follows redirects, so X-Plex-Token can't reach another host.
	private fun restClient(): RestClient =
		RestClient.builder()
			.baseUrl(baseUrl())
			.defaultHeaders { headers ->
				IDENTITY_HEADERS.forEach { (name, key) -> headers.set(name, headerValue(key)) }
				headers.accept = listOf(MediaType.APPLICATION_JSON)
			}
			.requestFactory(requestFactory)
			.build()
}

/** Reads one response, turning a missing or mistyped field into [PlexTvException.UnexpectedResponse] that names [call]. */
private class Parsed(private val call: String) {

	fun unexpected(what: String): Nothing = throw PlexTvException.UnexpectedResponse("plex.tv answered $call with $what")

	fun JsonNode.text(name: String): String = get(name)?.takeIf { it.isString }?.stringValue() ?: unexpected("no string $name")

	fun JsonNode.flag(name: String): Boolean = get(name)?.takeIf { it.isBoolean }?.booleanValue() ?: unexpected("no boolean $name")

	fun JsonNode.elements(name: String): List<JsonNode> =
		takeIf { it.isArray }?.let { array -> (0 until array.size()).map { array.get(it) } } ?: unexpected("no array of $name")

	fun JsonNode.provides(role: String): Boolean = text("provides").split(',').any { it.trim() == role }

	// The expiry only determines when to refresh. Plex checks the token when serving resources.
	fun JsonNode.toJwt(): PlexTvJwt {
		val raw = text("auth_token")
		val token = PlexToken.parseOrNull(raw) ?: unexpected("an invalid auth_token")
		val parts = raw.split('.')
		if (parts.size != JWT_PARTS || parts.any { it.isEmpty() }) unexpected("an invalid JWT")
		val expiresAt = try {
			val claims = JSON.readTree(Base64.getUrlDecoder().decode(parts[1]))
			val exp = claims.get("exp")?.takeIf { it.isIntegralNumber && it.canConvertToLong() } ?: unexpected("no integer exp")
			Instant.ofEpochSecond(exp.longValue())
		} catch (_: IllegalArgumentException) {
			unexpected("invalid JWT encoding")
		} catch (_: JacksonException) {
			unexpected("invalid JWT claims")
		} catch (_: DateTimeException) {
			unexpected("invalid JWT expiry")
		}
		return PlexTvJwt(token, expiresAt)
	}

	fun JsonNode.toServer(): PlexServer = PlexServer(
		id = text("clientIdentifier"),
		name = text("name"),
		owned = flag("owned"),
		accessToken = PlexToken.parseOrNull(text("accessToken")) ?: unexpected("a server accessToken that isn't a token"),
		connections = (get("connections") ?: unexpected("no connections")).elements("connections").map { it.toConnection() },
	)

	fun JsonNode.toConnection(): PlexServerConnection = PlexServerConnection(
		uri = parseBaseUrlOrNull(text("uri")) ?: unexpected("a connection uri that isn't an http or https URL"),
		local = flag("local"),
		relay = flag("relay"),
	)
}
