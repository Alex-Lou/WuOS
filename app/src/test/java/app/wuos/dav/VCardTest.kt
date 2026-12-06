package app.wuos.dav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VCardTest {
    private val sophie = """
        BEGIN:VCARD
        VERSION:3.0
        UID:abc-1
        FN:Sophie Martin
        N:Martin;Sophie;;;
        TEL;TYPE=CELL:06 12 34 56 78
        item1.TEL;TYPE=WORK,VOICE:01 23 45 67 89
        EMAIL;TYPE=INTERNET,HOME:sophie.martin@exemple.fr
        ORG:Atelier\, Paris;Dessin
        NOTE:Ligne 1\nLigne 2
        BDAY:19900314
        ADR;TYPE=HOME:;;1 rue X;Paris;;75001;France
        PHOTO;ENCODING=b;TYPE=JPEG:AAAA
         BBBB
        END:VCARD
    """.trimIndent()

    @Test fun readsWhatWuOSShowsAndKeepsTheRest() {
        val c = VCard.parse(sophie)!!
        assertEquals("abc-1", c.uid)
        assertEquals("Sophie Martin", c.name)
        assertEquals("Sophie", c.given); assertEquals("Martin", c.family)
        assertEquals(listOf(Card.Typed("cell", "06 12 34 56 78"), Card.Typed("work", "01 23 45 67 89")), c.phones)
        assertEquals(Card.Typed("home", "sophie.martin@exemple.fr"), c.emails.single())
        assertEquals("Atelier, Paris", c.org)
        assertEquals("Ligne 1\nLigne 2", c.note)
        assertEquals("1990-03-14", Match.date(c.birthday))
        // Address and photo (unfolded) kept untouched.
        assertEquals(listOf("ADR;TYPE=HOME:;;1 rue X;Paris;;75001;France", "PHOTO;ENCODING=b;TYPE=JPEG:AAAABBBB"), c.extra)
    }

    @Test fun writesBackWithoutLosingAnything() {
        val c = VCard.parse(sophie)!!
        val again = VCard.parse(VCard.write(c))!!
        assertEquals(c, again)
    }

    @Test fun longLinesAreFoldedAndComeBack() {
        val c = Card(uid = "u", name = "Éléonore " + "é".repeat(80), note = "x".repeat(300))
        val text = VCard.write(c)
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 })
        assertEquals(c.name, VCard.parse(text)!!.name)
        assertEquals(c.note, VCard.parse(text)!!.note)
    }

    @Test fun noNameTakesTheNumber() {
        val c = VCard.parse("BEGIN:VCARD\nVERSION:3.0\nTEL:0612\nEND:VCARD")!!
        assertEquals("0612", c.name)
        assertEquals("cell", c.phones.single().type)
    }

    @Test fun notACard() = assertEquals(null, VCard.parse("hello"))

    @Test fun samePersonTwice() {
        val a = Card(uid = "", name = "Sophie Martin", phones = listOf(Card.Typed("cell", "+33 6 12 34 56 78")))
        val b = Card(uid = "", name = "sophie  martin", phones = listOf(Card.Typed("cell", "06 12 34 56 78")), emails = listOf(Card.Typed("home", "s@x.fr")))
        assertTrue(Match.same(a, b))
        assertFalse(Match.same(a, b.copy(phones = listOf(Card.Typed("cell", "07 00 00 00 00")))))
        assertFalse(Match.same(a, b.copy(name = "Sophie Durand")))
        val m = Match.merged(a, b)
        assertEquals(1, m.phones.size); assertEquals(1, m.emails.size)
    }
}

class SyncPlanTest {
    private fun l(id: Long, href: String?, etag: String? = "e", dirty: Boolean = false, deleted: Boolean = false) = Match.Local(id, href, etag, dirty, deleted)

    @Test fun eachCaseGoesTheRightWay() {
        val local = listOf(
            l(1, "/b/same.vcf"),                         // unchanged
            l(2, "/b/changed.vcf"),                      // changed on the server
            l(3, "/b/edited.vcf", dirty = true),         // edited here
            l(4, null, dirty = true),                    // new here
            l(5, "/b/deleted.vcf", deleted = true),      // deleted here
            l(6, "/b/gone.vcf"),                         // deleted on the server
            l(7, null, deleted = true),                  // new then deleted here
        )
        val remote = mapOf(
            "/b/same.vcf" to "e", "/b/changed.vcf" to "f", "/b/edited.vcf" to "e",
            "/b/deleted.vcf" to "e", "https://mail.memocat.fr/b/new%40x.vcf" to "e",
        )
        val p = Match.plan(local, remote)
        assertEquals(listOf(5L), p.deleteOnServer.map { it.id })
        assertEquals(listOf(7L), p.purge)
        assertEquals(listOf(3L, 4L), p.send)
        assertEquals(listOf("https://mail.memocat.fr/b/new%40x.vcf"), p.fetch)
        assertEquals(mapOf(2L to "/b/changed.vcf"), p.refresh)
        assertEquals(listOf(6L), p.goneFromServer)
    }

    @Test fun anEmptyServerNeverWipesThePhone() {
        val local = (1L..10L).map { l(it, "/b/$it.vcf") }
        assertTrue(Match.plan(local, emptyMap()).goneFromServer.isEmpty())
    }

    @Test fun hrefSpellingsMatch() = assertEquals(Match.path("/b/a@x.vcf"), Match.path("https://h/b/a%40x.vcf"))
}

class MultistatusTest {
    @Test fun readsHrefsAndEtags() {
        val xml = """<?xml version="1.0"?>
            <D:multistatus xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:carddav">
              <D:response><D:href>/dav/card/alex/default/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/><C:addressbook/></D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
              </D:response>
              <D:response><D:href>/dav/card/alex/default/a.vcf</D:href>
                <D:propstat><D:prop><D:getetag>"1"</D:getetag><D:resourcetype/></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
                <D:propstat><D:prop><D:displayname/></D:prop><D:status>HTTP/1.1 404 Not Found</D:status></D:propstat>
              </D:response>
            </D:multistatus>"""
        val items = Dav.multistatus(xml)
        assertEquals(2, items.size)
        assertEquals("\"1\"", items[1].props["getetag"]!!.textContent)
        assertFalse("displayname" in items[1].props)
        assertEquals(1, items[0].props["resourcetype"]!!.getElementsByTagNameNS(Dav.CARDDAV, "addressbook").length)
    }
}
