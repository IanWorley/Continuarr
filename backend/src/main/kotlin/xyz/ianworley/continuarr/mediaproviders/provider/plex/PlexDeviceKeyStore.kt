package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean

private const val TABLE = "plex_device_key"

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
		val publicJwk = runCatching {
			repository.publicJwk() ?: run {
				val key = generatePlexDeviceKey()
				repository.insertIfMissing(key.privateKeyPkcs8, key.publicJwk)
				repository.publicJwk()
			}
		}.getOrElse { throw IllegalStateException("Couldn't read or create the Plex device key in $TABLE", it) }
		return checkNotNull(publicJwk) { "$TABLE has no row after inserting the Plex device key" }
	}
}
