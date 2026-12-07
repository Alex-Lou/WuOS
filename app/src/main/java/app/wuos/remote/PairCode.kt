package app.wuos.remote

import java.security.MessageDigest

/**
 * The pairing code: six digits shown on the phone and on the PC, so that
 * you can see both sides hold the same two certificates (nobody in the
 * middle). Same recipe as WuLink's: the two certificates' SHA-256 digests,
 * the smaller first (so both sides get the same order), hashed again; the
 * first 4 bytes make a number, whose last six digits are the code.
 * Without Android: tested on its own (PairCodeTest).
 */
object PairCode {
    /** « 123 456 ». */
    fun code(a: ByteArray, b: ByteArray): String {
        val (first, second) = if (compare(a, b) <= 0) a to b else b to a
        val h = MessageDigest.getInstance("SHA-256").digest(first + second)
        var n = 0L
        for (i in 0 until 4) n = (n shl 8) or (h[i].toLong() and 0xff)
        val six = "%06d".format(n % 1_000_000)
        return six.substring(0, 3) + " " + six.substring(3)
    }

    /** The code from two fingerprints written in hex (as RemoteKeys gives them); null if one is not hex. */
    fun codeOfHex(a: String, b: String): String? {
        val x = fromHex(a) ?: return null
        val y = fromHex(b) ?: return null
        return code(x, y)
    }

    fun fromHex(s: String): ByteArray? {
        if (s.isEmpty() || s.length % 2 != 0) return null
        return ByteArray(s.length / 2) { i -> (s.substring(2 * i, 2 * i + 2).toIntOrNull(16) ?: return null).toByte() }
    }

    /** Byte by byte, each from 0 to 255 (not -128 to 127); a shorter one first if it is the start of the other. */
    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val d = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return a.size - b.size
    }
}
