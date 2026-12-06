package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriBuilder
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
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

private const val CONNECT_TIMEOUT_SECONDS = 5L
private const val READ_TIMEOUT_SECONDS = 30L
private const val DEVICE_JWT_LIFETIME_MINUTES = 5L
private val PLEX_TV_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS)
private val PLEX_TV_READ_TIMEOUT: Duration = Duration.ofSeconds(READ_TIMEOUT_SECONDS)
private val DEVICE_JWT_LIFETIME: Duration = Duration.ofMinutes(DEVICE_JWT_LIFETIME_MINUTES)

private const val PINS_PATH = "/api/v2/pins"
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

/** A plex.tv PIN. [authToken] is null until the admin approves it, and plex.tv hands it out only once. */
data class PlexPin(val id: Long, val code: String, val expiresAt: Instant, val authToken: PlexToken?)

/** A server from plex.tv's resources. [id] is its clientIdentifier. [accessToken]'s toString hides it. */
data class PlexServer(val id: String, val name: String, val owned: Boolean, val accessToken: PlexToken, val connections: List<PlexServerConnection>)

data class PlexServerConnection(val uri: URI, val local: Boolean, val relay: Boolean)

/** No message holds a token, a device JWT, or a response body. */
sealed class PlexTvException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
	class Unreachable(message: String, cause: Throwable? = null) : PlexTvException(message, cause)

	class UnexpectedResponse(message: String, cause: Throwable? = null) : PlexTvException(message, cause)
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

/**
 * plex.tv's PIN and resources API. Every call reads the base URL and the identity headers from app_settings, so an UPDATE
 * takes effect without a restart. A failed call is not retried.
 */
class PlexTvClient(
	private val appSettings: AppSettings,
	private val deviceKey: PlexDeviceKeyStore,
	private val clock: Clock = Clock.systemUTC(),
	readTimeout: Duration = PLEX_TV_READ_TIMEOUT,
) {

	private val requestFactory = JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(PLEX_TV_CONNECT_TIMEOUT).build())
		.apply { setReadTimeout(readTimeout) }

	/** Creates a strong PIN that registers the stored public JWK with plex.tv. */
	fun createPin(): PlexPin {
		val body = JSON.writeValueAsString(mapOf("jwk" to JSON.readTree(deviceKey.publicJwk())))
		return send(HttpMethod.POST, PINS_PATH, { builder, _ -> builder.path(PINS_PATH).queryParam("strong", true) }, body = body) { it.toPin() }
	}

	/** Polls a PIN with a device JWT signed by the stored key. */
	fun pollPin(id: Long): PlexPin {
		val path = "$PINS_PATH/$id"
		return send(HttpMethod.GET, path, { builder, identity ->
			builder.path(path).queryParam("deviceJWT", deviceKey.deviceJwt(identity.clientId, Instant.now(clock), DEVICE_JWT_LIFETIME))
		}) { it.toPin() }
	}

	/** The account's servers, the resources whose `provides` includes `server`, fetched with the account [token]. */
	fun resources(token: PlexToken): List<PlexServer> = send(
		HttpMethod.GET,
		RESOURCES_PATH,
		{ builder, _ -> builder.path(RESOURCES_PATH).queryParam("includeHttps", 1).queryParam("includeRelay", 1).queryParam("includeIPv6", 1) },
		token = token,
	) { body -> body.elements(RESOURCES_PATH).filter { it.provides(SERVER) }.map { it.toServer() } }

	private class Identity(val headers: List<Pair<String, String>>) {
		val clientId: String get() = headers.first().second
	}

	private fun identity() = Identity(IDENTITY_HEADERS.map { (header, key) -> header to headerValue(key) })

	private fun headerValue(key: String): String = appSettings.get<String>(key).takeIf { value -> value.all { it in HEADER_CHARACTERS } }
		?: throw IllegalStateException("The app_settings value for $key isn't printable ASCII, so it can't be an HTTP header")

	private fun baseUrl(): URI {
		val raw = appSettings.get<String>(AppSettingKeys.PLEX_TV_BASE_URL)
		return parseBaseUrlOrNull(raw)
			?: throw IllegalStateException("The app_settings value for ${AppSettingKeys.PLEX_TV_BASE_URL} isn't an http or https base URL")
	}

	// [label] names the call in messages without its query, which can hold a device JWT. exchange() decodes nothing, so
	// Spring never builds an exception that quotes the body.
	@Suppress("LongParameterList")
	private fun <T> send(
		method: HttpMethod,
		label: String,
		uri: (UriBuilder, Identity) -> UriBuilder,
		body: String? = null,
		token: PlexToken? = null,
		parse: Parsed.(JsonNode) -> T,
	): T {
		val call = "$method $label"
		val identity = identity()
		val request = restClient(identity).method(method).uri { uri(it, identity).build() }
		token?.let { request.header(TOKEN_HEADER, it.plaintext()) }
		body?.let { request.contentType(MediaType.APPLICATION_JSON).body(it) }
		return try {
			request.exchange { _, response ->
				val status = response.statusCode
				if (!status.is2xxSuccessful) throw PlexTvException.UnexpectedResponse("plex.tv answered $call with ${status.value()}")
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
			// Spring names the request URL without its query, so the device JWT stays out.
			throw PlexTvException.Unreachable("Can't reach plex.tv for $call", e)
		}
	}

	// The JDK client never follows redirects, so X-Plex-Token can't reach another host.
	private fun restClient(identity: Identity): RestClient =
		RestClient.builder()
			.baseUrl(baseUrl())
			.defaultHeaders { headers ->
				identity.headers.forEach { (name, value) -> headers.set(name, value) }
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

	fun JsonNode.toPin(): PlexPin {
		val id = get("id")?.takeIf { it.isIntegralNumber && it.canConvertToLong() }?.longValue() ?: unexpected("no integer id")
		val expiresAt = try {
			Instant.parse(text("expiresAt"))
		} catch (_: DateTimeParseException) {
			unexpected("an expiresAt that isn't an instant")
		}
		// plex.tv sends "authToken": null while the PIN waits, so only an absent field is unexpected.
		val rawToken = (get("authToken") ?: unexpected("no authToken")).takeUnless { it.isNull }
		val authToken = rawToken?.let { node ->
			(if (node.isString) PlexToken.parseOrNull(node.stringValue()) else null) ?: unexpected("an authToken that isn't a token")
		}
		return PlexPin(id, text("code"), expiresAt, authToken)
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
