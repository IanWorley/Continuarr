package xyz.ianworley.continuarr.mediaproviders.provider.plex

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

// The single device key row. See 0008-plex-device-key.sql. Nothing writes it through JPA, so private_key and
// public_jwk are never overwritten.
@Entity
@Table(name = "plex_device_key")
class PlexDeviceKeyRow(
	@Id val id: Short,
	val privateKey: String,
	val publicJwk: String,
	val plexTvJwt: String?,
	val plexTvJwtExpiresAt: Instant?,
	val createdAt: Instant,
)

interface PlexDeviceKeyRepository : Repository<PlexDeviceKeyRow, Short> {

	@Query("SELECT public_jwk FROM plex_device_key WHERE id = 1", nativeQuery = true)
	fun publicJwk(): String?

	@Query("SELECT private_key FROM plex_device_key WHERE id = 1", nativeQuery = true)
	fun privateKey(): String?

	@Query("SELECT k.plexTvJwt AS token, k.plexTvJwtExpiresAt AS expiresAt FROM PlexDeviceKeyRow k WHERE k.id = 1 AND k.plexTvJwt IS NOT NULL")
	fun storedJwt(): StoredJwt?

	@Transactional
	@Modifying
	@Query("UPDATE PlexDeviceKeyRow k SET k.plexTvJwt = :token, k.plexTvJwtExpiresAt = :expiresAt WHERE k.id = 1")
	fun updateJwt(token: String?, expiresAt: Instant?): Int

	// ON CONFLICT keeps a key another start inserted first. JPA has no way to say it.
	@Transactional
	@Modifying
	@Query(
		"INSERT INTO plex_device_key (id, private_key, public_jwk) VALUES (1, :privateKey, :publicJwk) ON CONFLICT (id) DO NOTHING",
		nativeQuery = true,
	)
	fun insertIfMissing(privateKey: String, publicJwk: String): Int
}

interface StoredJwt {
	val token: String
	val expiresAt: Instant?
}
