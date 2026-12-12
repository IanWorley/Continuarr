package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import xyz.ianworley.continuarr.settings.AppSettingKeys
import xyz.ianworley.continuarr.settings.AppSettings
import xyz.ianworley.continuarr.settings.get
import java.time.Clock
import java.time.Duration
import java.time.Instant

private const val DEVICE_JWT_LIFETIME_MINUTES = 5L
private val DEVICE_JWT_LIFETIME = Duration.ofMinutes(DEVICE_JWT_LIFETIME_MINUTES)
private val REFRESH_WINDOW = Duration.ofDays(1)

/** Access to plex.tv for a device whose public key Plex already knows. */
class PlexDeviceAuth(
	private val client: PlexTvClient,
	private val keys: PlexDeviceKeyStore,
	private val appSettings: AppSettings,
	private val clock: Clock = Clock.systemUTC(),
) {
	private val log = LoggerFactory.getLogger(PlexDeviceAuth::class.java)

	// A late rejection must not clear a newer JWT from another request.
	@Synchronized
	fun resources(): List<PlexServer> = try {
		client.resources(currentToken())
	} catch (failure: PlexTvException) {
		if (failure.status == HttpStatus.UNPROCESSABLE_CONTENT.value()) clear()
		log.warn("Could not fetch Plex servers: {}", failure.message)
		throw failure
	}

	@Synchronized
	fun clear() {
		keys.saveJwt(null)
	}

	private fun currentToken(): PlexToken {
		val stored = keys.jwt()
		if (stored != null && stored.expiresAt >= Instant.now(clock) + REFRESH_WINDOW) return stored.token

		val nonce = client.nonce()
		val clientId = appSettings.get<String>(AppSettingKeys.PLEX_CLIENT_ID)
		val refreshed = client.token(keys.deviceJwt(clientId, Instant.now(clock), DEVICE_JWT_LIFETIME, nonce))
		if (refreshed.expiresAt <= Instant.now(clock)) throw PlexTvException.UnexpectedResponse("plex.tv issued an expired JWT")
		keys.saveJwt(refreshed)
		return refreshed.token
	}
}
