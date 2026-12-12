package xyz.ianworley.continuarr.mediaproviders.provider.plex

import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import xyz.ianworley.continuarr.TestcontainersConfiguration
import java.io.PrintWriter
import java.io.StringWriter
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val CONCURRENT_STARTS = 2
private const val CONCURRENT_ROUNDS = 20
private const val DEVICE_JWT_LIFETIME_SECONDS = 300L
private const val CLIENT_ID_KEY = "continuarr.plex-tv.client-id"
private const val TABLE = "plex_device_key"
private const val ED25519_KEY_BYTES = 32
private const val JWT_PARTS = 3
private const val HASH_PREFIX_CHARS = 12

// Every Ed25519 private key in PKCS#8 base64 starts with this fixed DER header.
private const val ED25519_PKCS8_PREFIX = "MC4CAQAwBQYDK2VwBCIE"

// plex-mock's DEVICE_JWT_CLOCK_SKEW.
private val CLOCK_SKEW = java.time.Duration.ofSeconds(60)

// toString keeps a failing assertion from printing the private key.
private data class StoredKey(val privateKey: String, val publicJwk: String, val createdAt: Instant) {
	override fun toString(): String =
		"StoredKey(privateKey sha256=${HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(privateKey.toByteArray())).take(HASH_PREFIX_CHARS)}, " +
			"publicJwk=$publicJwk, createdAt=$createdAt)"
}

private fun rootCauseMessages(failure: Throwable): String = generateSequence(failure) { it.cause }.joinToString(" <- ") { it.message.orEmpty() }

@SpringBootTest
@ExtendWith(OutputCaptureExtension::class)
@Import(TestcontainersConfiguration::class)
class PlexDeviceKeyStoreTest(
	@Autowired private val jdbcClient: JdbcClient,
	@Autowired private val repository: PlexDeviceKeyRepository,
) {

	private val json = JsonMapper.builder().build()
	private val base64Url = Base64.getUrlEncoder().withoutPadding()

	private fun storedKeys(): List<StoredKey> =
		jdbcClient.sql("SELECT private_key, public_jwk, created_at FROM plex_device_key")
			.query { rs, _ -> StoredKey(rs.getString("private_key"), rs.getString("public_jwk"), rs.getTimestamp("created_at").toInstant()) }
			.list()

	private fun storedKey(): StoredKey = storedKeys().single()

	private fun deleteKey() {
		jdbcClient.sql("DELETE FROM plex_device_key").update()
	}

	private fun withInsertTrigger(body: String, block: () -> Unit) {
		jdbcClient.sql("CREATE FUNCTION plex_device_key_test_trigger() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN $body END $$").update()
		jdbcClient.sql(
			"CREATE TRIGGER plex_device_key_test BEFORE INSERT ON plex_device_key FOR EACH ROW EXECUTE FUNCTION plex_device_key_test_trigger()",
		).update()
		try {
			block()
		} finally {
			jdbcClient.sql("DROP TRIGGER plex_device_key_test ON plex_device_key").update()
			jdbcClient.sql("DROP FUNCTION plex_device_key_test_trigger()").update()
		}
	}

	private fun startupFailure(): Throwable? {
		var failure: Throwable? = null
		ApplicationContextRunner()
			.withBean(PlexDeviceKeyStore::class.java, repository)
			.run { failure = it.startupFailure }
		return failure
	}

	// Leaves a key in place for the next test, as startup would.
	@AfterTest
	fun restoreKey() {
		PlexDeviceKeyStore(repository).ensureKey()
	}

	@Test
	fun `startup leaves one row holding an Ed25519 key and its public JWK`() {
		val key = storedKeys().single()
		val jwk = json.readTree(key.publicJwk)
		val x = jwk.get("x").stringValue()

		assertEquals(listOf("OKP", "Ed25519"), listOf(jwk.get("kty").stringValue(), jwk.get("crv").stringValue()))
		assertEquals(ed25519Thumbprint(x), jwk.get("kid").stringValue())
		val signature = Signature.getInstance("Ed25519").run {
			initSign(privateKey(key))
			update(TABLE.toByteArray())
			sign()
		}
		val verified = Signature.getInstance("Ed25519").run {
			initVerify(publicKeyFromX(x))
			update(TABLE.toByteArray())
			verify(signature)
		}
		assertTrue(verified, "the stored public JWK verifies what the stored private key signs")
	}

	@Test
	fun `a second start keeps the key`() {
		val before = storedKey()

		PlexDeviceKeyStore(repository).afterPropertiesSet()

		assertEquals(before, storedKey())
	}

	@Test
	fun `two starts at once leave one key that both of them return`() {
		val executor = Executors.newFixedThreadPool(CONCURRENT_STARTS)
		try {
			repeat(CONCURRENT_ROUNDS) {
				deleteKey()
				val barrier = CyclicBarrier(CONCURRENT_STARTS)
				val returned = (1..CONCURRENT_STARTS)
					.map { executor.submit<String> { barrier.await(); PlexDeviceKeyStore(repository).ensureKey() } }
					.map { it.get(1, TimeUnit.MINUTES) }

				assertEquals(listOf(storedKey().publicJwk), returned.distinct())
			}
		} finally {
			executor.shutdownNow()
		}
	}

	@Test
	fun `a failed insert fails startup naming plex_device_key`() {
		deleteKey()

		withInsertTrigger("RAISE EXCEPTION 'planted insert failure';") {
			val failure = assertNotNull(startupFailure())

			assertContains(rootCauseMessages(failure), TABLE)
			assertContains(rootCauseMessages(failure), "planted insert failure")
		}
		assertEquals(emptyList(), storedKeys())
	}

	@Test
	fun `a read-back that finds no row fails startup naming plex_device_key`() {
		deleteKey()

		// Returning NULL from a BEFORE trigger skips the insert without an error.
		withInsertTrigger("RETURN NULL;") {
			val failure = assertNotNull(startupFailure())

			assertContains(rootCauseMessages(failure), "$TABLE has no row after inserting the Plex device key")
		}
	}

	@Test
	fun `a rejected device row keeps the private key out of startup errors and logs`(output: CapturedOutput) {
		deleteKey()
		jdbcClient.sql("ALTER TABLE plex_device_key ADD CONSTRAINT plex_device_key_test CHECK (length(private_key) < 5) NOT VALID").update()
		try {
			val failure = assertNotNull(startupFailure())
			val trace = StringWriter().also { failure.printStackTrace(PrintWriter(it)) }.toString()

			assertContains(trace, "Couldn't read or create the Plex device key in $TABLE")
			assertContains(trace, "plex_device_key_test")
			assertFalse(ED25519_PKCS8_PREFIX in trace)
			assertFalse(ED25519_PKCS8_PREFIX in output.all)
		} finally {
			jdbcClient.sql("ALTER TABLE plex_device_key DROP CONSTRAINT plex_device_key_test").update()
		}
	}

	@Test
	fun `a device JWT signed with the stored key passes plex-mock's checks`() {
		val key = storedKey()
		val jwk = json.readTree(key.publicJwk)
		val clientId = jdbcClient.sql("SELECT config_value FROM app_settings WHERE config_key = :key")
			.param("key", CLIENT_ID_KEY).query(String::class.java).single()
		val now = Instant.now(Clock.systemUTC())
		val header = """{"alg":"EdDSA","kid":"${jwk.get("kid").stringValue()}","typ":"JWT"}"""
		val claims = """{"aud":"plex.tv","iss":"$clientId","iat":${now.epochSecond},"exp":${now.epochSecond + DEVICE_JWT_LIFETIME_SECONDS}}"""
		val signingInput = "${encode(header)}.${encode(claims)}"
		val signature = Signature.getInstance("Ed25519").run {
			initSign(privateKey(key))
			update(signingInput.toByteArray(Charsets.US_ASCII))
			sign()
		}

		assertTrue(plexMockVerifies("$signingInput.${base64Url.encodeToString(signature)}", jwk, clientId, now))
	}

	@Test
	fun `creating a key logs its public JWK and never its private key`(output: CapturedOutput) {
		deleteKey()

		PlexDeviceKeyStore(repository).afterPropertiesSet()

		val key = storedKey()
		assertContains(output.out, "Plex device key ready in $TABLE: ${key.publicJwk}")
		assertFalse(key.privateKey in output.all)
	}

	private fun encode(text: String) = base64Url.encodeToString(text.toByteArray())

	private fun privateKey(key: StoredKey) =
		KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(key.privateKey)))

	private fun publicKeyFromX(x: String) = KeyFactory.getInstance("Ed25519")
		.generatePublic(X509EncodedKeySpec(HexFormat.of().parseHex("302a300506032b6570032100") + Base64.getUrlDecoder().decode(x)))

	/**
	 * The checks plex-mock's tv/Jwt.kt makes at commit 7f6cb85: Jwk.parse for an OKP key, then DeviceJwt.verifies for
	 * EdDSA. plex-mock builds with Elide, not Gradle, so this ports them instead of calling them.
	 */
	private fun plexMockVerifies(raw: String, jwk: JsonNode, clientId: String, now: Instant): Boolean {
		val kid = jwk.get("kid")?.takeIf { it.isString }?.stringValue()
		val x = jwk.get("x")?.takeIf { it.isString }?.let { Base64.getUrlDecoder().decode(it.stringValue()) }
		if (kid == null || jwk.get("kty")?.stringValue() != "OKP" || jwk.get("crv")?.stringValue() != "Ed25519" || x?.size != ED25519_KEY_BYTES) return false
		val parts = raw.split('.')
		if (parts.size != JWT_PARTS) return false
		val (encodedHeader, encodedClaims, encodedSignature) = parts
		val header = json.readTree(Base64.getUrlDecoder().decode(encodedHeader).decodeToString())
		val claims = json.readTree(Base64.getUrlDecoder().decode(encodedClaims).decodeToString())
		val iat = claims.get("iat")?.takeIf { it.isNumber }?.longValue()?.let(Instant::ofEpochSecond)
		val exp = claims.get("exp")?.takeIf { it.isNumber }?.longValue()?.let(Instant::ofEpochSecond)
		return header.get("alg")?.stringValue() == "EdDSA" &&
			header.get("kid")?.stringValue() == kid &&
			claims.get("aud")?.stringValue() == "plex.tv" &&
			claims.get("iss")?.stringValue() == clientId &&
			iat != null && exp != null && !iat.isAfter(now + CLOCK_SKEW) && now.isBefore(exp + CLOCK_SKEW) &&
			Signature.getInstance("Ed25519").run {
				initVerify(publicKeyFromX(jwk.get("x").stringValue()))
				update("$encodedHeader.$encodedClaims".toByteArray(Charsets.US_ASCII))
				verify(Base64.getUrlDecoder().decode(encodedSignature))
			}
	}
}
