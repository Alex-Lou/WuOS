package app.wuos.tower

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.wuos.control.Keys
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/**
 * This phone's owner key for the emergency control (« phone » in the control
 * file): ECDSA P-256 made inside Android's Keystore, never exportable. It signs
 * without asking the fingerprint each time (it must stay usable), but the only
 * screen that uses it, « Tour de contrôle », opens behind the fingerprint.
 */
object OwnerKey {
    private const val VAULT = "AndroidKeyStore"
    private const val ALIAS = "wuos_owner_phone"

    private fun store() = KeyStore.getInstance(VAULT).apply { load(null) }

    fun exists(): Boolean = runCatching { store().containsAlias(ALIAS) }.getOrDefault(false)

    /** Makes the key (once: an existing one is kept). False when the Keystore refused. */
    fun create(): Boolean = exists() || runCatching {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, VAULT).apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
        }.generateKeyPair()
        true
    }.getOrDefault(false)

    /** Its public key as the control file holds it (SPKI DER, base64); null when there is none. */
    fun publicB64(): String? = runCatching { store().getCertificate(ALIAS)?.publicKey?.encoded?.let(Keys::b64) }.getOrNull()

    /** [data] signed (DER, base64); null when the key is gone. */
    fun sign(data: ByteArray): String? = runCatching {
        val key = store().getKey(ALIAS, null) as? PrivateKey ?: return null
        Keys.sign(key, data)
    }.getOrNull()
}
