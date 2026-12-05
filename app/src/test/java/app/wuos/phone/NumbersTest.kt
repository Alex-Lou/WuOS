package app.wuos.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumbersTest {
    @Test fun countryAndFlag() {
        assertEquals("France", Numbers.read("0612345678").country?.name)
        assertEquals("🇫🇷", Numbers.read("+33612345678").country?.flag)
        assertEquals("Belgique", Numbers.read("+32471234567").country?.name)
        assertEquals("Luxembourg", Numbers.read("00352621123456").country?.name) // 352, not 35…
        assertEquals("Maroc", Numbers.read("+212612345678").country?.name)
        assertEquals("États-Unis / Canada", Numbers.read("+15551234567").country?.name)
        assertNull(Numbers.read("3631").country) // short number
        assertNull(Numbers.read("").country)
    }

    @Test fun kindOfLine() {
        assertEquals("Mobile", Numbers.read("06 12 34 56 78").kind)
        assertEquals("Mobile", Numbers.read("+33712345678").kind)
        assertEquals("Fixe · Île-de-France", Numbers.read("0145678901").kind)
        assertEquals("Fixe · Sud-Est", Numbers.read("0478123456").kind)
        assertEquals("Box internet", Numbers.read("0912345678").kind)
        assertEquals("Numéro gratuit", Numbers.read("0800123456").kind)
        assertEquals("Numéro spécial, peut être payant", Numbers.read("0892123456").kind)
        assertEquals("Mobile", Numbers.read("+262692123456").kind)
        assertNull(Numbers.read("+32471234567").kind)
    }

    @Test fun telemarketingRanges() {
        assertTrue(Numbers.read("0162123456").telemarketing)
        assertTrue(Numbers.read("+33948123456").telemarketing)
        assertTrue(Numbers.read("05 69 12 34 56").telemarketing)
        assertTrue(Numbers.read("0947512345").telemarketing) // overseas
        assertFalse(Numbers.read("0947012345").telemarketing)
        assertFalse(Numbers.read("0164123456").telemarketing)
        assertFalse(Numbers.read("0612345678").telemarketing)
    }

    @Test fun readsInPairs() {
        assertEquals("06 12 34 56 78", Numbers.format("0612345678"))
        assertEquals("06 12 3", Numbers.format("06123"))
        assertEquals("+33 6 12 34 56 78", Numbers.format("+33612345678"))
        assertEquals("+33", Numbers.format("+33"))
        assertEquals("+32 47 12 34 56", Numbers.format("+3247123456"))
        assertEquals("3631", Numbers.format("3631"))
        assertEquals("*#06#", Numbers.format("*#06#"))
        assertEquals("+9", Numbers.format("+9")) // no country yet: as typed
    }
}
