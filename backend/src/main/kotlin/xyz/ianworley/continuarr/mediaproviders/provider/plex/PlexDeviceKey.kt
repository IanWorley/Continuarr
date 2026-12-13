package xyz.ianworley.continuarr.mediaproviders.provider.plex

import tools.jackson.databind.json.JsonMapper
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat

private const val ED25519 = "Ed25519"
private const val ED25519_KEY_BYTES = 32

/** The DER header of an X.509-encoded Ed25519 public key. The raw 32-byte key follows it. */
private val ED25519_X509_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100")

private val BASE64URL = Base64.getUrlEncoder().withoutPadding()
private val JSON = JsonMapper.builder().build()
private const val PLEX_TV_AUDIENCE = "plex.tv"

/** A new key pair in the form plex_device_key stores it. [toString] hides the private key. */
class NewPlexDeviceKey(val privateKeyPkcs8: String, val publicJwk: String) {

	override fun toString(): String = "NewPlexDeviceKey(hidden)"
}

fun generatePlexDeviceKey(): NewPlexDeviceKey {
	val pair = KeyPairGenerator.getInstance(ED25519).generateKeyPair()
	return NewPlexDeviceKey(Base64.getEncoder().encodeToString(pair.private.encoded), ed25519Jwk(pair.public))
}

/** The public JWK plex.tv registers, with the RFC 7638 thumbprint as its `kid`. */
fun ed25519Jwk(publicKey: PublicKey): String {
	val encoded = publicKey.encoded
	check(encoded.size == ED25519_X509_PREFIX.size + ED25519_KEY_BYTES && encoded.copyOf(ED25519_X509_PREFIX.size).contentEquals(ED25519_X509_PREFIX)) {
		"Not an X.509-encoded Ed25519 public key"
	}
	val x = BASE64URL.encodeToString(encoded.copyOfRange(ED25519_X509_PREFIX.size, encoded.size))
	return """{"kty":"OKP","crv":"Ed25519","x":"$x","kid":"${ed25519Thumbprint(x)}"}"""
}

/** RFC 7638: SHA-256 over the required members in lexicographic order with no whitespace, as RFC 8037 section 2 lists them for OKP. */
fun ed25519Thumbprint(x: String): String {
	val members = """{"crv":"Ed25519","kty":"OKP","x":"$x"}"""
	return BASE64URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(members.toByteArray(Charsets.US_ASCII)))
}

/**
 * A device JWT for plex.tv, signed with [privateKeyPkcs8]. It carries the claims plex-mock's tv/Jwt.kt checks: the
 * `kid` of [publicJwk] in the header, and `aud`, `iss` ([clientId]), `iat`, and `exp` in the claims.
 */
fun signDeviceJwt(privateKeyPkcs8: String, publicJwk: String, clientId: String, issuedAt: Instant, lifetime: Duration, nonce: String): String {
	val kid = JSON.readTree(publicJwk).get("kid").stringValue()
	val header = JSON.createObjectNode().put("alg", "EdDSA").put("kid", kid).put("typ", "JWT")
	val claims = JSON.createObjectNode()
		.put("aud", PLEX_TV_AUDIENCE)
		.put("iss", clientId)
		.put("nonce", nonce)
		.put("iat", issuedAt.epochSecond)
		.put("exp", (issuedAt + lifetime).epochSecond)
	val signingInput = "${BASE64URL.encodeToString(JSON.writeValueAsBytes(header))}.${BASE64URL.encodeToString(JSON.writeValueAsBytes(claims))}"
	val privateKey = KeyFactory.getInstance(ED25519).generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyPkcs8)))
	val signature = Signature.getInstance(ED25519).run {
		initSign(privateKey)
		update(signingInput.toByteArray(Charsets.US_ASCII))
		sign()
	}
	return "$signingInput.${BASE64URL.encodeToString(signature)}"
}
