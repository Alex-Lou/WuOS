package app.wuos.phone

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTextTest {
    private val zone = ZoneId.of("Europe/Paris")

    @Test fun numbersWrittenDifferentlyAreTheSame() {
        assertTrue(PhoneText.sameNumber("06 12 34 56 78", "+33 6 12 34 56 78"))
        assertTrue(PhoneText.sameNumber("+34 612 345 678", "612345678"))
        assertFalse(PhoneText.sameNumber("06 12 34 56 78", "06 12 34 56 79"))
        assertFalse(PhoneText.sameNumber("", ""))
    }

    @Test fun theDirectoryFindsNamesByNumber() {
        val anya = Person(1, "Anya", listOf(Number("+33 6 12 34 56 78")))
        val dir = PhoneText.directory(listOf(anya, Person(2, "Sam", listOf(Number("0612345678")))))
        assertEquals("Anya", dir[PhoneText.key("06.12.34.56.78")]?.name) // the first one keeps it
        assertEquals("Anya, 0700000000", PhoneText.title(listOf("0612345678", "0700000000"), dir))
    }

    @Test fun callsInARowMakeOneLine() {
        val c = { id: Long, n: String, t: Int -> Call(id, n, null, t, 0) }
        val groups = PhoneText.groupCalls(listOf(c(1, "0612345678", 3), c(2, "+33612345678", 5), c(3, "0612345678", 1), c(4, "0700000000", 2)))
        assertEquals(listOf(2, 1, 1), groups.map { it.count })
        assertEquals(PhoneText.Kind.MISSED, PhoneText.kind(groups[0].first.type))
    }

    @Test fun datesRead() {
        val now = Instant.parse("2026-12-03T19:00:00Z")
        val at = { s: String -> Instant.parse(s).toEpochMilli() }
        assertEquals("14:05", PhoneText.day(at("2026-12-03T13:05:00Z"), now, zone))
        assertEquals("hier", PhoneText.day(at("2026-12-02T10:00:00Z"), now, zone))
        assertEquals("lundi", PhoneText.day(at("2026-11-30T10:00:00Z"), now, zone))
        assertEquals("Hier", PhoneText.dayTitle(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3)))
        assertEquals("Lundi 30 novembre", PhoneText.dayTitle(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 3)))
        assertEquals("2 min 05", PhoneText.duration(125))
        assertEquals("", PhoneText.duration(0))
    }

    @Test fun searchIgnoresAccentsAndFindsNumbers() {
        val people = listOf(Person(1, "Élodie Martin", listOf(Number("06 12 34 56 78"))), Person(2, "Sam", listOf(Number("0700000000"))))
        assertEquals(listOf("Élodie Martin"), PhoneText.search(people, "elo").map { it.name })
        assertEquals(listOf("Élodie Martin"), PhoneText.search(people, "3456").map { it.name })
        assertEquals("ÉM", PhoneText.initials("Élodie Martin"))
        assertEquals("#", PhoneText.initials("+33 6"))
    }

    @Test fun aCallOrAConversationIsFoundByNameOrNumber() {
        assertTrue(PhoneText.matches("Élodie Martin", listOf("06 12 34 56 78"), ""))
        assertTrue(PhoneText.matches("Élodie Martin", listOf("06 12 34 56 78"), "MART"))
        assertTrue(PhoneText.matches("Élodie Martin", listOf("06 12 34 56 78"), "34 56"))
        assertFalse(PhoneText.matches("Élodie Martin", listOf("06 12 34 56 78"), "sam"))
        assertFalse(PhoneText.matches("", listOf("0612345678"), "7")) // one digit: too vague
    }

    @Test fun theCallsWithSomeoneAreTheirs() {
        val g = { id: Long, n: String -> CallGroup(Call(id, n, null, 1, 0), 1) }
        val log = listOf(g(1, "0612345678"), g(2, "0700000000"), g(3, "+33 6 12 34 56 78"), g(4, "0612345678"))
        assertEquals(listOf(1L, 3L, 4L), PhoneText.callsWith(log, listOf("06 12 34 56 78")).map { it.first.id })
        assertEquals(listOf(1L, 3L), PhoneText.callsWith(log, listOf("06 12 34 56 78"), max = 2).map { it.first.id })
        assertTrue(PhoneText.callsWith(log, emptyList()).isEmpty())
    }
}
