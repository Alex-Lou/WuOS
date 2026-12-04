package app.wuos.phone

import app.wuos.phone.ContactForm.Field
import app.wuos.phone.ContactForm.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactFormTest {
    private fun phone(id: Long?, v: String, type: Int = 2) = Field(id, Kind.PHONE, v, type)

    @Test fun changedAddedRemovedAndBlankDropped() {
        val old = listOf(phone(1, "0601"), phone(2, "0602"), phone(3, "0603"))
        val new = listOf(phone(1, "0601"), phone(2, " 0699 "), phone(null, "0700"), phone(null, "   "))
        val c = ContactForm.diff(old, new)
        assertEquals(listOf(phone(2, "0699")), c.updates)
        assertEquals(listOf(phone(null, "0700")), c.inserts)
        assertEquals(listOf(3L), c.deletes)
    }

    @Test fun aTypeChangeIsAnUpdate() {
        val c = ContactForm.diff(listOf(phone(1, "0601", 2)), listOf(phone(1, "0601", 1)))
        assertEquals(listOf(phone(1, "0601", 1)), c.updates)
        assertEquals(emptyList<Field>(), c.inserts)
    }

    @Test fun clearedFieldIsDeleted() {
        val c = ContactForm.diff(listOf(phone(1, "0601")), listOf(phone(1, "")))
        assertEquals(listOf(1L), c.deletes)
    }

    @Test fun theNameFromBothParts() {
        assertEquals("Marie Curie", ContactForm.Form(" Marie ", "Curie").name)
        assertEquals("Curie", ContactForm.Form("", "Curie").name)
    }
}
