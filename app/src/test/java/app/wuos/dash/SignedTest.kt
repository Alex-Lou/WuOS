package app.wuos.dash

import org.junit.Assert.assertEquals
import org.junit.Test

class SignedTest {
    @Test fun fingerprintsAreSha256() {
        (JournalProvider.FAMILY.values + Signed.WUOS).forEach { assertEquals(it, 32, Signed.bytes(it).size) }
    }

    @Test fun bytesReadHex() {
        assertEquals(listOf(0x4B.toByte(), 0xFF.toByte()), Signed.bytes("4B:FF").toList())
    }
}
