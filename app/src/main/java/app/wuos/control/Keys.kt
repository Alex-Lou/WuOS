package app.wuos.control

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The owners' keys and signatures, as the control file holds them: public keys
 * in SPKI DER, signatures ECDSA P-256 / SHA-256 in DER, both in base64.
 * Pure Kotlin (java.security), tested.
 */
object Keys {
    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String): ByteArray? = runCatching { Base64.getDecoder().decode(text.trim()) }.getOrNull()

    /** A P-256 public key from its base64 SPKI; null when it is not one. */
    fun publicKey(b64: String): PublicKey? = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(b64) ?: return null)) as ECPublicKey
        key.takeIf { it.params.order == PaperKey.N && it.params.curve.field.fieldSize == 256 }
    }.getOrNull()

    /** [data] signed with [key] (a paper key, or one of Android's Keystore): DER, base64. */
    fun sign(key: PrivateKey, data: ByteArray): String =
        b64(Signature.getInstance("SHA256withECDSA").apply { initSign(key); update(data) }.sign())

    /** Is [sig] (DER, base64) [data] signed by [pub] (SPKI, base64)? Never throws. */
    fun verify(pub: String, data: ByteArray, sig: String): Boolean = runCatching {
        val key = publicKey(pub) ?: return false
        val raw = unb64(sig) ?: return false
        Signature.getInstance("SHA256withECDSA").apply { initVerify(key); update(data) }.verify(raw)
    }.getOrDefault(false)

    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** An owner's id: its role and the first 4 hex of its key's SHA-256 (« phone-6f14 »). */
    fun ownerId(role: String, pub: String): String = "$role-" + sha256Hex(unb64(pub) ?: ByteArray(0)).take(4)
}
