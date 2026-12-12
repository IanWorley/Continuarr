package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import java.time.Duration
import java.time.Instant

private const val TABLE = "plex_device_key"

// Postgres puts every value of a rejected row in its error detail, the private key included.
private val POSTGRES_DETAIL = Regex("""Detail:[^\]\n]*""")

/**
 * The Ed25519 key Continuarr signs plex.tv requests with, in the single plex_device_key row. plex.tv knows Continuarr by
 * this key, so it is created once at startup and never replaced.
 */
class PlexDeviceKeyStore(private val repository: PlexDeviceKeyRepository) : InitializingBean {

	private val log = LoggerFactory.getLogger(PlexDeviceKeyStore::class.java)

	override fun afterPropertiesSet() {
		log.info("Plex device key ready in {}: {}", TABLE, ensureKey())
	}

	/**
	 * Returns the stored public JWK. When no row exists, makes one attempt to generate a key and insert it, and two
	 * callers at once both read back the row that won. Throws IllegalStateException naming plex_device_key when the
	 * attempt fails, so startup never continues without a key.
	 */
	fun ensureKey(): String {
		attempt(null) { repository.publicJwk() }?.let { return it }
		val key = attempt(null) { generatePlexDeviceKey() }
		val publicJwk = attempt(key) {
			repository.insertIfMissing(key.privateKeyPkcs8, key.publicJwk)
			repository.publicJwk()
		}
		return checkNotNull(publicJwk) { "$TABLE has no row after inserting the Plex device key" }
	}

	/** The public JWK plex.tv registers. Startup created it, so a missing row means someone deleted it. */
	fun publicJwk(): String = checkNotNull(repository.publicJwk()) { "$TABLE has no row" }

	/** A device JWT signed with the stored key, issued at [issuedAt] and valid for [lifetime]. */
	fun deviceJwt(clientId: String, issuedAt: Instant, lifetime: Duration, nonce: String): String =
		signDeviceJwt(checkNotNull(repository.privateKey()) { "$TABLE has no row" }, publicJwk(), clientId, issuedAt, lifetime, nonce)

	fun jwt(): PlexTvJwt? {
		val stored = repository.storedJwt() ?: return null
		val token = PlexToken.parseOrNull(stored.token) ?: return null
		return PlexTvJwt(token, stored.expiresAt ?: return null)
	}

	fun saveJwt(jwt: PlexTvJwt?) {
		check(repository.updateJwt(jwt?.token?.plaintext(), jwt?.expiresAt) == 1) { "$TABLE has no row" }
	}

	private fun <T> attempt(generated: NewPlexDeviceKey?, step: () -> T): T =
		runCatching(step).getOrElse { throw keyStoreFailure(it, generated) }

	/**
	 * The failure's messages without the database's row detail or the generated private key. It carries no cause, because
	 * the cause's own message holds the row.
	 */
	private fun keyStoreFailure(failure: Throwable, generated: NewPlexDeviceKey?): IllegalStateException {
		val messages = generateSequence(failure) { it.cause }
			.joinToString(" <- ") { "${it.javaClass.name}: ${it.message.orEmpty().replace(POSTGRES_DETAIL, "Detail: (hidden)")}" }
		val redacted = generated?.let { messages.replace(it.privateKeyPkcs8, "(hidden)") } ?: messages
		return IllegalStateException("Couldn't read or create the Plex device key in $TABLE: $redacted").apply {
			stackTrace = failure.stackTrace
		}
	}
}
