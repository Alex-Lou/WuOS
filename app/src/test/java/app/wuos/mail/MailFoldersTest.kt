package app.wuos.mail

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailFoldersTest {
    @Test fun favourites() {
        val q = Jmap.list("a1", null, null, flagged = true)[0].second["filter"]!!.jsonObject
        assertEquals("\$flagged", q["hasKeyword"]!!.jsonPrimitive.content)
        assertTrue("inMailbox" !in q)
    }

    @Test fun folders() {
        val (name, args, _) = Jmap.newMailbox("a1", "Factures")
        assertEquals("Mailbox/set", name)
        assertEquals("Factures", args["create"]!!.jsonObject["box"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("false", Jmap.destroyMailbox("a1", "m9").second["onDestroyRemoveEmails"]!!.jsonPrimitive.content)
        assertEquals("m9", Jmap.destroyMailbox("a1", "m9").second["destroy"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals(setOf("a", "b"), Jmap.inMailboxes(setOf("a", "b"))["mailboxIds"]!!.jsonObject.keys)
    }

    @Test fun ids() {
        val a = Jmap.answers("""{"methodResponses":[["Email/query",{"ids":["m1","m2"]},"ids"]]}""").getValue("ids")
        assertEquals(listOf("m1", "m2"), Jmap.readIds(a))
    }

    @Test fun binSweep() {
        val now = 100 * Bin.DAY
        val (notes, due) = Bin.sweep(mapOf("old" to now - 31 * Bin.DAY, "mid" to now - 10 * Bin.DAY, "gone" to 0L), listOf("old", "mid", "new"), now, 30)
        assertEquals(listOf("old"), due)
        // A new mail is noted now; one no longer there is forgotten.
        assertEquals(mapOf("mid" to now - 10 * Bin.DAY, "new" to now), notes)
    }

    @Test fun binLeft() {
        val now = 100 * Bin.DAY
        assertEquals(30, Bin.left(null, now, 30))
        assertEquals(20, Bin.left(now - 10 * Bin.DAY, now, 30))
        assertEquals(0, Bin.left(now - 40 * Bin.DAY, now, 30))
    }
}
