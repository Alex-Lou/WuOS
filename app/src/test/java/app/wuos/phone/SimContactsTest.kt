package app.wuos.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class SimContactsTest {
    @Test fun whatACardKeeps() {
        assertEquals("Anya" to "+33612345678", SimContacts.fit("  Anya ", "+33 6 12 34 56 78"))
        assertEquals("Jean-Christoph" to "0612345678", SimContacts.fit("Jean-Christophe Martin", "06.12.34.56.78"))
        assertEquals("Jean" to "0612", SimContacts.fit("Jean Martin", "0612", max = 5)) // no space left at the end
    }
}
