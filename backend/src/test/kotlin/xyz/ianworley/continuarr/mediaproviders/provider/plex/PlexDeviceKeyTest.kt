package xyz.ianworley.continuarr.mediaproviders.provider.plex

import tools.jackson.databind.json.JsonMapper
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// RFC 8037 appendix A.2 and A.3: an Ed25519 public key and its RFC 7638 thumbprint.
private const val RFC_8037_X = "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo"
private const val RFC_8037_THUMBPRINT = "kPrK_qmxVWaYVA9wwBF6Iuo3vVzz7TxHCTwXBygrS4k"
private const val SIGNED = "signed by the device key"

private fun publicKeyFromX(x: String) = KeyFactory.getInstance("Ed25519")
	.generatePublic(X509EncodedKeySpec(HexFormat.of().parseHex("302a300506032b6570032100") + Base64.getUrlDecoder().decode(x)))

class PlexDeviceKeyTest {

	private val json = JsonMapper.builder().build()

	@Test
	fun `the thumbprint matches RFC 8037's example`() {
		assertEquals(RFC_8037_THUMBPRINT, ed25519Thumbprint(RFC_8037_X))
	}

	@Test
	fun `the JWK for RFC 8037's key is an OKP Ed25519 JWK with the thumbprint as kid`() {
		val jwk = json.readTree(ed25519Jwk(publicKeyFromX(RFC_8037_X)))

		assertEquals(
			mapOf("kty" to "OKP", "crv" to "Ed25519", "x" to RFC_8037_X, "kid" to RFC_8037_THUMBPRINT),
			jwk.properties().associate { (name, value) -> name to value.stringValue() },
		)
	}

	@Test
	fun `a generated key's public JWK verifies what its private key signs`() {
		val key = generatePlexDeviceKey()
		val privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(key.privateKeyPkcs8)))
		val signature = Signature.getInstance("Ed25519").run {
			initSign(privateKey)
			update(SIGNED.toByteArray())
			sign()
		}

		val jwk = json.readTree(key.publicJwk)
		val verified = Signature.getInstance("Ed25519").run {
			initVerify(publicKeyFromX(jwk.get("x").stringValue()))
			update(SIGNED.toByteArray())
			verify(signature)
		}

		assertTrue(verified)
		assertEquals(ed25519Thumbprint(jwk.get("x").stringValue()), jwk.get("kid").stringValue())
	}

	@Test
	fun `toString hides the private key`() {
		val key = generatePlexDeviceKey()

		assertFalse(key.privateKeyPkcs8 in key.toString())
	}
}
