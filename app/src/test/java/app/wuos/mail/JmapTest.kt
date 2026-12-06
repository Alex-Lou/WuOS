package app.wuos.mail

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JmapTest {
    @Test fun session() {
        val s = Jmap.session("""{"apiUrl":"/jmap/","primaryAccounts":{"urn:ietf:params:jmap:mail":"a1"},"capabilities":{}}""", "https://mail.memocat.fr")
        assertEquals("https://mail.memocat.fr/jmap/", s?.apiUrl)
        assertEquals("a1", s?.accountId)
        assertNull(Jmap.session("""{"apiUrl":"https://x/jmap","primaryAccounts":{}}""", "https://x"))
        // An inside name: still our server.
        assertEquals("https://mail.memocat.fr/jmap/", Jmap.session("""{"apiUrl":"https://vm/jmap/","primaryAccounts":{"urn:ietf:params:jmap:mail":"a1"}}""", "https://mail.memocat.fr")?.apiUrl)
    }

    @Test fun pushOnOurServer() {
        val s = Jmap.session(
            """{"apiUrl":"https://vm/jmap/","eventSourceUrl":"https://vm/jmap/eventsource/?types={types}&closeafter={closeafter}&ping={ping}","primaryAccounts":{"urn:ietf:params:jmap:mail":"a1"}}""",
            "https://mail.memocat.fr",
        )!!
        assertEquals("https://mail.memocat.fr/jmap/eventsource/?types=*&closeafter=no&ping=60", Jmap.pushUrl(s.eventSourceUrl))
        assertEquals("", Jmap.session("""{"apiUrl":"/jmap/","primaryAccounts":{"urn:ietf:params:jmap:mail":"a1"}}""", "https://x")!!.eventSourceUrl)
        assertTrue(Jmap.isChange("""data: {"@type":"StateChange","changed":{"a1":{"Email":"s2"}}}"""))
        assertFalse(Jmap.isChange("""data: {"interval":60}"""))
        assertFalse(Jmap.isChange("event: state"))
    }

    @Test fun requestShape() {
        val r = Jmap.json.parseToJsonElement(Jmap.request(*Jmap.list("a1", "inbox1", null))).jsonObject
        val calls = r["methodCalls"]!!.jsonArray
        assertEquals("Email/query", calls[0].jsonArray[0].jsonPrimitive.content)
        assertEquals("Email/get", calls[1].jsonArray[0].jsonPrimitive.content)
        assertEquals("q", calls[1].jsonArray[1].jsonObject["#ids"]!!.jsonObject["resultOf"]!!.jsonPrimitive.content)
    }

    @Test fun unreadOnly() {
        val q = Jmap.list("a1", "inbox1", null, unreadOnly = true)[0].second["filter"]!!.jsonObject
        assertEquals("\$seen", q["notKeyword"]!!.jsonPrimitive.content)
        assertFalse("notKeyword" in Jmap.list("a1", "inbox1", null)[0].second["filter"]!!.jsonObject)
    }

    @Test fun linesAndMail() {
        val body = """{"methodResponses":[
          ["Email/query",{"ids":["m1"]},"q"],
          ["Email/get",{"list":[{"id":"m1","subject":"Salut","from":[{"name":"Anya","email":"anya@memocat.fr"}],
            "receivedAt":"2026-12-05T09:00:00Z","preview":"Coucou","keywords":{"${'$'}flagged":true},"mailboxIds":{"inbox1":true}}]},"l"]]}"""
        val lines = Jmap.readLines(Jmap.answers(body).getValue("l"))
        assertEquals(1, lines.size)
        assertTrue(lines[0].unread)
        assertTrue(lines[0].flagged)
        assertEquals("Anya", lines[0].from?.shown)

        val open = """{"methodResponses":[["Email/get",{"list":[{"id":"m1","subject":"Salut","from":[{"name":null,"email":"a@b.fr"}],
          "to":[],"receivedAt":"2026-12-05T09:00:00Z","messageId":["x@y"],"references":null,
          "textBody":[{"partId":"1","type":"text/html"}],"htmlBody":[{"partId":"1","type":"text/html"}],
          "bodyValues":{"1":{"value":"<p>Bonjour</p>"}},"mailboxIds":{"inbox1":true}}]},"o"]]}"""
        val m = Jmap.readMail(Jmap.answers(open).getValue("o"))!!
        assertEquals("<p>Bonjour</p>", m.text)
        assertTrue(m.html)
        assertEquals("x@y", m.messageId)
        assertEquals("a@b.fr", m.from?.shown)
    }

    @Test(expected = MailError::class) fun errorIsThrown() {
        Jmap.answers("""{"methodResponses":[["error",{"type":"forbidden"},"mb"]]}""")
    }

    @Test fun setErrors() {
        assertNull(Jmap.setErrors(Jmap.json.parseToJsonElement("""{"created":{"draft":{"id":"e1"}}}""").jsonObject))
        assertEquals("Adresse refusée", Jmap.setErrors(Jmap.json.parseToJsonElement("""{"notCreated":{"s":{"type":"invalidProperties","description":"Adresse refusée"}}}""").jsonObject))
    }

    @Test fun addresses() {
        assertEquals(listOf(Address("Paul", "paul@x.fr"), Address("", "anne@y.fr")), Jmap.parseAddresses("Paul <paul@x.fr>, anne@y.fr"))
        assertEquals(emptyList<Address>(), Jmap.parseAddresses(" "))
        assertNull(Jmap.parseAddresses("paul"))
        assertFalse(Jmap.parseAddresses("a@b.fr; c@d.fr").isNullOrEmpty())
    }

    @Test fun sendKeepsTheThread() {
        val reply = Mail("m1", "Salut", null, emptyList(), emptyList(), "", "", false, "x@y", listOf("w@z"), emptySet())
        val calls = Jmap.send("a1", Identity("i1", "Cybwu", "cybwu@memocat.fr"), listOf(Address("", "a@b.fr")), emptyList(), "Re: Salut", "Ok", "dr", "se", reply)
        val mail = calls[0].second["create"]!!.jsonObject["draft"]!!.jsonObject
        assertEquals(listOf("w@z", "x@y"), mail["references"]!!.jsonArray.map { it.jsonPrimitive.content })
        val after = calls[1].second["onSuccessUpdateEmail"]!!.jsonObject["#s"]!!.jsonObject
        assertTrue("mailboxIds/se" in after)
    }

    @Test fun sendWithItsLookGoesAsTextAndHtml() {
        val me = Identity("i1", "Cybwu", "cybwu@memocat.fr")
        val plain = Jmap.send("a1", me, listOf(Address("", "a@b.fr")), emptyList(), "Salut", "Ok", "dr", null, null)[0].second["create"]!!.jsonObject["draft"]!!.jsonObject
        assertFalse("htmlBody" in plain)
        val rich = Jmap.send("a1", me, listOf(Address("", "a@b.fr")), emptyList(), "Salut", "Ok", "dr", null, null, "<p><b>Ok</b></p>")[0].second["create"]!!.jsonObject["draft"]!!.jsonObject
        assertEquals("h", rich["htmlBody"]!!.jsonArray[0].jsonObject["partId"]!!.jsonPrimitive.content)
        assertEquals("<p><b>Ok</b></p>", rich["bodyValues"]!!.jsonObject["h"]!!.jsonObject["value"]!!.jsonPrimitive.content)
        assertEquals("b", rich["textBody"]!!.jsonArray[0].jsonObject["partId"]!!.jsonPrimitive.content)
    }

    @Test fun aDraftStaysInDraftsAndReplacesTheOldOne() {
        val me = Identity("i1", "Cybwu", "cybwu@memocat.fr")
        val call = Jmap.saveDraft("a1", me, emptyList(), emptyList(), "", "Pas fini", "dr", null, "", replaces = "old").second
        val draft = call["create"]!!.jsonObject["draft"]!!.jsonObject
        assertEquals(setOf("dr"), draft["mailboxIds"]!!.jsonObject.keys)
        assertTrue("\$draft" in draft["keywords"]!!.jsonObject.keys)
        assertEquals(listOf("old"), call["destroy"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse("destroy" in Jmap.saveDraft("a1", me, emptyList(), emptyList(), "", "x", "dr", null, "", replaces = null).second)
    }

    @Test fun aConversationIsEverythingFromOrToThePerson() {
        val q = Jmap.conversation("a1", "anya@memocat.fr")[0].second["filter"]!!.jsonObject
        assertEquals("OR", q["operator"]!!.jsonPrimitive.content)
        val keys = q["conditions"]!!.jsonArray.map { it.jsonObject.keys.single() to it.jsonObject.values.single().jsonPrimitive.content }
        assertEquals(listOf("from" to "anya@memocat.fr", "to" to "anya@memocat.fr"), keys)
    }
}
