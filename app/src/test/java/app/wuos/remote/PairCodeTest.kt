package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairCodeTest {
    private val a = ByteArray(32) { 0x01 }
    private val b = ByteArray(32) { (0xf0 + it % 16).toByte() }

    @Test fun sameOnBothSidesWhicheverOrder() {
        assertEquals(PairCode.code(a, b), PairCode.code(b, a))
    }

    @Test fun knownVector() {
        // a = 32 × 01, b = f0 f1 … ff f0 f1 … ff (high bytes: sorted as unsigned, so a comes first).
        assertEquals("875 629", PairCode.code(a, b))
    }

    @Test fun hexIsRead() {
        assertEquals(PairCode.code(a, b), PairCode.codeOfHex("01".repeat(32), (0 until 32).joinToString("") { "%02x".format(0xf0 + it % 16) }))
        assertNull(PairCode.codeOfHex("zz", "01"))
        assertNull(PairCode.codeOfHex("abc", "01"))
    }
}
