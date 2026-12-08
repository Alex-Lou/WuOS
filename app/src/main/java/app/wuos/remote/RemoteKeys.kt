package app.wuos.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.security.auth.x500.X500Principal

/**
 * This phone for KDE Connect: its name there (a random id, kept) and its
 * certificate, whose key never leaves the phone's vault (Android Keystore).
 * A PC is known by its certificate's fingerprint once paired: another
 * certificate under the same name is refused.
 */
class RemoteKeys(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("remote", Context.MODE_PRIVATE)

    /** 32 letters and digits: KDE Connect wants 32 to 38 (and the certificate's name the same). */
    val deviceId: String
        @Synchronized get() = prefs.getString("id", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("id", it).commit()
        }

    private val store: KeyStore by lazy { KeyStore.getInstance(VAULT).apply { load(null) } }

    @Synchronized
    private fun ensureKey() {
        if (store.containsAlias(ALIAS)) return
        val year = 365L * 24 * 3600 * 1000
        val now = System.currentTimeMillis()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, VAULT).apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=$deviceId, O=KDE, OU=Kde connect"))
                    .setCertificateSerialNumber(BigInteger.TEN)
                    .setCertificateNotBefore(Date(now - year)) // a PC whose clock is a little behind
                    .setCertificateNotAfter(Date(now + 10 * year))
                    .build(),
            )
            generateKeyPair()
        }
    }

    /** Our own certificate's SHA-256 (32 bytes), for the pairing code. */
    fun ownDigest(): ByteArray {
        ensureKey()
        return MessageDigest.getInstance("SHA-256").digest((store.getCertificate(ALIAS) as X509Certificate).encoded)
    }

    /**
     * TLS with our certificate; the other side's is taken if [expect] (its
     * fingerprint) is null — a PC not paired yet — or if it matches.
     */
    fun tls(expect: String?): Pair<SSLContext, Pinned> {
        ensureKey()
        val pinned = Pinned(expect)
        return SSLContext.getInstance("TLS").apply { init(arrayOf(OurKey()), arrayOf(pinned), null) } to pinned
    }

    /**
     * A side link to the paired PC (video, sound, backups): TCP to the port it
     * offered at [host], then TLS as the client, taken only if the PC shows
     * the certificate [fingerprint]. Blocking: never on the main thread.
     */
    fun openPinned(host: String, port: Int, fingerprint: String, timeoutMs: Int = 4000): SSLSocket {
        val c = Socket()
        try {
            c.connect(InetSocketAddress(host, port), timeoutMs)
            c.tcpNoDelay = true
            val (tls, _) = tls(fingerprint)
            return (tls.socketFactory.createSocket(c, host, port, true) as SSLSocket).apply {
                useClientMode = true
                startHandshake()
            }
        } catch (e: Exception) {
            runCatching { c.close() }
            throw e
        }
    }

    private inner class OurKey : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS.takeIf { ec(keyType) }
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS.takeIf { ec(keyType) }
        override fun getCertificateChain(alias: String?) = arrayOf(store.getCertificate(ALIAS) as X509Certificate)
        override fun getPrivateKey(alias: String?) = store.getKey(ALIAS, null) as PrivateKey
        private fun ec(keyType: String?) = keyType == null || keyType.startsWith("EC") || keyType == "GENERIC"
    }

    /** Takes the other side's certificate if it is the one expected (or any, the first time), and keeps it. */
    class Pinned(private val expect: String?) : X509ExtendedTrustManager() {
        @Volatile var seen: X509Certificate? = null; private set

        private fun check(chain: Array<out X509Certificate>?) {
            val cert = chain?.firstOrNull() ?: throw CertificateException("pas de certificat")
            if (expect != null && fingerprint(cert) != expect) throw CertificateException("ce n'est pas le PC jumelé")
            seen = cert
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val VAULT = "AndroidKeyStore"
        private const val ALIAS = "wuos_remote"

        fun fingerprint(cert: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }

        /** The name in a certificate (KDE Connect puts the device's id there). */
        fun nameIn(cert: X509Certificate): String? =
            Regex("CN=([^,]+)").find(cert.subjectX500Principal.name)?.groupValues?.get(1)
    }
}
