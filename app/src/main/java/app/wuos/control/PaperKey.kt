package app.wuos.control

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * « Code de secours »: the owners' paper key (docs/controle-urgence.md). The
 * code is 32 random bytes, shown in base32 by groups of 4 (13 groups). The
 * private key = HKDF-SHA256(ikm = those 32 bytes, salt = "wu-owner-paper",
 * info = "p256"), 32 bytes reduced modulo n of P-256 (0 becomes 1). The code is
 * never stored: typed to sign, then forgotten. Pure Kotlin (java.security), tested.
 */
object PaperKey {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    // P-256 (FIPS 186-4, D.1.2.3).
    private val P = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    val N = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
    private val A = P - BigInteger.valueOf(3)
    private val GX = BigInteger("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296", 16)
    private val GY = BigInteger("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5", 16)

    /** P-256's parameters, as java.security names them. */
    val params: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    }

    /** 32 new random bytes: a new code. */
    fun newCode(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    /** The code as written on paper: « AAAQ EAYE … DYPQ ». */
    fun show(raw: ByteArray): String {
        require(raw.size == 32)
        val bits = BigInteger(1, raw).shiftLeft(4)
        val text = (0 until 52).map { i -> ALPHABET[bits.shiftRight(5 * (51 - i)).toInt() and 31] }.joinToString("")
        return text.chunked(4).joinToString(" ")
    }

    /** The 13 groups of 4 of a code. */
    fun groups(raw: ByteArray): List<String> = show(raw).split(' ')

    /**
     * The 32 bytes of a typed code; null when it is not one (a letter missing,
     * or a typo the last bits show). Any case; spaces and dashes ignored; 0, 1
     * and 8 read as O, I and B (base32 has none of them).
     */
    fun read(typed: String): ByteArray? {
        val text = typed.uppercase().filter { !it.isWhitespace() && it != '-' }
            .replace('0', 'O').replace('1', 'I').replace('8', 'B')
        if (text.length != 52 || text.any { it !in ALPHABET }) return null
        var bits = BigInteger.ZERO
        for (c in text) bits = bits.shiftLeft(5).or(BigInteger.valueOf(ALPHABET.indexOf(c).toLong()))
        if (bits.testBit(0) || bits.testBit(1) || bits.testBit(2) || bits.testBit(3)) return null
        val value = bits.shiftRight(4).toByteArray()
        // BigInteger's bytes: maybe a leading 0, maybe fewer than 32.
        val out = ByteArray(32)
        val from = maxOf(0, value.size - 32)
        System.arraycopy(value, from, out, 32 - (value.size - from), value.size - from)
        return out
    }

    /** The private number d from the code's bytes. */
    fun scalar(raw: ByteArray): BigInteger {
        val prk = hmac("wu-owner-paper".toByteArray(), raw)
        val okm = hmac(prk, "p256".toByteArray() + byteArrayOf(1))
        val d = BigInteger(1, okm).mod(N)
        return if (d.signum() == 0) BigInteger.ONE else d
    }

    fun privateKey(raw: ByteArray): PrivateKey =
        KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(scalar(raw), params))

    fun publicKey(raw: ByteArray): PublicKey {
        val (x, y) = multiply(scalar(raw))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params))
    }

    /** The paper key's public key, as the control file holds it (SPKI DER, base64). */
    fun publicB64(raw: ByteArray): String = Keys.b64(publicKey(raw).encoded)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    // d·G on P-256, in plain affine coordinates (a few milliseconds; only for the public key).
    private fun multiply(d: BigInteger): Pair<BigInteger, BigInteger> {
        var result: Pair<BigInteger, BigInteger>? = null
        var addend: Pair<BigInteger, BigInteger>? = GX to GY
        for (i in 0 until d.bitLength()) {
            if (d.testBit(i)) result = add(result, addend)
            addend = add(addend, addend)
        }
        return result ?: error("d·G at infinity")
    }

    private fun add(p: Pair<BigInteger, BigInteger>?, q: Pair<BigInteger, BigInteger>?): Pair<BigInteger, BigInteger>? {
        if (p == null) return q
        if (q == null) return p
        val (x1, y1) = p
        val (x2, y2) = q
        val slope = if (x1 == x2) {
            if ((y1 + y2).mod(P).signum() == 0) return null
            (x1.pow(2).multiply(BigInteger.valueOf(3)) + A).multiply(y1.shiftLeft(1).modInverse(P)).mod(P)
        } else {
            (y2 - y1).multiply((x2 - x1).modInverse(P)).mod(P)
        }
        val x3 = (slope.pow(2) - x1 - x2).mod(P)
        val y3 = (slope.multiply(x1 - x3) - y1).mod(P)
        return x3 to y3
    }
}
